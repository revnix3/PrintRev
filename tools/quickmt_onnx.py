#!/usr/bin/env python3
"""Turns a quickmt model (CTranslate2 format) into two small int8 ONNX files the app can run.

quickmt models (https://huggingface.co/quickmt, CC-BY-4.0) are plain pre-norm transformers. This reads the
weights from model.bin and writes the graph by hand, so no PyTorch is needed: only numpy, onnx, onnxruntime.

encoder.onnx: input_ids, attention_mask -> last_hidden_state, cross.N.key, cross.N.value
decoder.onnx: input_ids, encoder_attention_mask, position, cross.N.*, past_key_values.N.* -> logits, present.N.*
The keys and values of the source sentence are computed once by the encoder instead of at every word.
"""
import os
import struct
import tempfile

import numpy as np
import onnx
from onnx import TensorProto, helper, numpy_helper

MAX_POSITIONS = 1024


def read_ct2(path):
    """Name -> array for every variable of a CTranslate2 model.bin (aliases resolved)."""
    types = {0: np.float32, 1: np.int8, 2: np.int16, 3: np.int32, 4: np.float16}
    with open(path, "rb") as f:
        def u(fmt):
            return struct.unpack(fmt, f.read(struct.calcsize(fmt)))[0]

        def s():
            return f.read(u("<H"))[:-1].decode()

        if u("<I") < 6:
            raise ValueError("model.bin is too old")
        if s() != "TransformerSpec":
            raise ValueError("not a transformer")
        u("<I")
        out = {}
        for _ in range(u("<I")):
            name, rank = s(), u("<B")
            shape = [u("<I") for _ in range(rank)]
            kind, size = u("<B"), u("<I")
            if kind == 5:  # bfloat16: the upper half of a float32
                data = (np.frombuffer(f.read(size), np.uint16).astype(np.uint32) << 16).view(np.float32)
            else:
                data = np.frombuffer(f.read(size), types[kind])
            out[name] = data.reshape(shape)
        for _ in range(u("<I")):
            alias = s()
            out[alias] = out[s()]
    return out


class Graph:
    """A tiny helper to write ONNX nodes one after another."""

    def __init__(self, weights):
        self.w = weights
        self.nodes, self.init, self.n = [], {}, 0

    def const(self, name, value):
        if name not in self.init:
            self.init[name] = numpy_helper.from_array(value, name)
        return name

    def ints(self, *v):
        return self.const("i_" + "_".join(map(str, v)).replace("-", "m"), np.array(v, np.int64))

    def f(self, v):
        return self.const(f"f_{v}", np.array(v, np.float32))

    def weight(self, name, transpose=False):
        v = self.w[name].astype(np.float32)
        return self.const(name + (".T" if transpose else ""), v.T.copy() if transpose else v)

    def op(self, kind, *inputs, outputs=1, name=None, **attrs):
        self.n += 1
        outs = [name] if name else [f"t{self.n}_{i}" for i in range(outputs)]
        self.nodes.append(helper.make_node(kind, list(inputs), outs, name=f"{kind}_{self.n}", **attrs))
        return outs[0] if len(outs) == 1 else outs

    def linear(self, x, scope):
        y = self.op("MatMul", x, self.weight(scope + "/weight", True))
        return self.op("Add", y, self.weight(scope + "/bias")) if scope + "/bias" in self.w else y

    def norm(self, x, scope):
        return self.op("LayerNormalization", x, self.weight(scope + "/gamma"), self.weight(scope + "/beta"),
                       axis=-1, epsilon=1e-6)

    def split_heads(self, x, heads):
        return self.op("Transpose", self.op("Reshape", x, self.ints(0, 0, heads, -1)), perm=[0, 2, 1, 3])

    def attend(self, q, k, v, bias, head_dim):
        a = self.op("MatMul", q, self.op("Transpose", k, perm=[0, 1, 3, 2]))
        a = self.op("Mul", a, self.f(float(head_dim) ** -0.5))
        if bias:
            a = self.op("Add", a, bias)
        a = self.op("MatMul", self.op("Softmax", a, axis=-1), v)
        return self.op("Reshape", self.op("Transpose", a, perm=[0, 2, 1, 3]), self.ints(0, 0, -1))

    def ffn(self, x, scope, activation):
        y = self.linear(self.norm(x, scope + "/layer_norm"), scope + "/linear_0")
        if activation == 0:
            y = self.op("Relu", y)
        elif activation in (1, 3):
            y = self.op("Gelu", y, approximate="tanh" if activation == 1 else "none")
        else:
            raise ValueError(f"activation {activation}")
        return self.op("Add", x, self.linear(y, scope + "/linear_1"))

    def pad_bias(self, mask):
        """0 where a source word is, a large negative number where there is padding."""
        m = self.op("Unsqueeze", self.op("Cast", mask, to=TensorProto.FLOAT), self.ints(1, 2))
        return self.op("Mul", self.op("Sub", self.f(1.0), m), self.f(-1e9))

    def model(self, inputs, outputs):
        g = helper.make_graph(self.nodes, "quickmt", inputs, outputs, list(self.init.values()))
        return helper.make_model(g, opset_imports=[helper.make_opsetid("", 20)], ir_version=9)


def build(weights):
    scalar = lambda n, d=0: int(np.asarray(weights.get(n, d)).reshape(-1)[0])
    if not scalar("encoder/pre_norm", 1) or not scalar("decoder/pre_norm", 1):
        raise ValueError("only pre-norm models are supported")
    heads = scalar("encoder/num_heads")
    dim = weights["encoder/embeddings_0/weight"].shape[1]
    hd = dim // heads
    enc_layers = len({n.split("/")[1] for n in weights if n.startswith("encoder/layer_") and n.split("/")[1][6:].isdigit()})
    dec_layers = len({n.split("/")[1] for n in weights if n.startswith("decoder/layer_") and n.split("/")[1][6:].isdigit()})
    F, I = TensorProto.FLOAT, TensorProto.INT64
    vi = helper.make_tensor_value_info

    def embed(g, scope, table, ids):
        x = g.op("Gather", g.weight(table), ids)
        flag = np.asarray(weights.get(scope + "/scale_embeddings", 0)).reshape(-1)[0]
        scale = float(dim) ** 0.5 if flag == 1 else float(flag)
        return x if scale in (0.0, 1.0) else g.op("Mul", x, g.f(scale))

    # ---- encoder
    g = Graph(weights)
    x = embed(g, "encoder", "encoder/embeddings_0/weight", "input_ids")
    pos = g.const("positions", weights["encoder/position_encodings/encodings"][:MAX_POSITIONS].astype(np.float32))
    length = g.op("Gather", g.op("Shape", "input_ids"), g.ints(1), axis=0)
    x = g.op("Add", x, g.op("Slice", pos, g.ints(0), length, g.ints(0)))
    bias = g.pad_bias("attention_mask")
    for i in range(enc_layers):
        s = f"encoder/layer_{i}"
        q, k, v = g.op("Split", g.linear(g.norm(x, s + "/self_attention/layer_norm"), s + "/self_attention/linear_0"),
                       outputs=3, axis=-1, num_outputs=3)
        a = g.attend(*(g.split_heads(t, heads) for t in (q, k, v)), bias, hd)
        x = g.op("Add", x, g.linear(a, s + "/self_attention/linear_1"))
        x = g.ffn(x, s + "/ffn", scalar("encoder/activation"))
    x = g.op("LayerNormalization", x, g.weight("encoder/layer_norm/gamma"), g.weight("encoder/layer_norm/beta"),
             axis=-1, epsilon=1e-6, name="last_hidden_state")
    outs = [vi("last_hidden_state", F, ["batch", "source", dim])]
    for i in range(dec_layers):
        k, v = g.op("Split", g.linear(x, f"decoder/layer_{i}/attention/linear_1"), outputs=2, axis=-1, num_outputs=2)
        for t, n in ((k, "key"), (v, "value")):
            g.op("Identity", g.split_heads(t, heads), name=f"cross.{i}.{n}")
            outs.append(vi(f"cross.{i}.{n}", F, ["batch", heads, "source", hd]))
    encoder = g.model([vi("input_ids", I, ["batch", "source"]), vi("attention_mask", I, ["batch", "source"])], outs)

    # ---- decoder, one word at a time
    g = Graph(weights)
    x = embed(g, "decoder", "decoder/embeddings/weight", "input_ids")
    pos = g.const("positions", weights["decoder/position_encodings/encodings"][:MAX_POSITIONS].astype(np.float32))
    x = g.op("Add", x, g.op("Gather", pos, "position"))
    bias = g.pad_bias("encoder_attention_mask")
    ins = [vi("input_ids", I, ["batch", 1]), vi("position", I, [1]), vi("encoder_attention_mask", I, ["batch", "source"])]
    outs = []
    for i in range(dec_layers):
        s = f"decoder/layer_{i}"
        q, k, v = g.op("Split", g.linear(g.norm(x, s + "/self_attention/layer_norm"), s + "/self_attention/linear_0"),
                       outputs=3, axis=-1, num_outputs=3)
        kv = {}
        for t, n in ((k, "key"), (v, "value")):
            past, now = f"past_key_values.{i}.decoder.{n}", f"present.{i}.decoder.{n}"
            kv[n] = g.op("Concat", past, g.split_heads(t, heads), axis=2, name=now)
            ins.append(vi(past, F, ["batch", heads, "past", hd]))
            outs.append(vi(now, F, ["batch", heads, "words", hd]))
        a = g.attend(g.split_heads(q, heads), kv["key"], kv["value"], None, hd)
        x = g.op("Add", x, g.linear(a, s + "/self_attention/linear_1"))
        q = g.linear(g.norm(x, s + "/attention/layer_norm"), s + "/attention/linear_0")
        ins += [vi(f"cross.{i}.{n}", F, ["batch", heads, "source", hd]) for n in ("key", "value")]
        a = g.attend(g.split_heads(q, heads), f"cross.{i}.key", f"cross.{i}.value", bias, hd)
        x = g.op("Add", x, g.linear(a, s + "/attention/linear_2"))
        x = g.ffn(x, s + "/ffn", scalar("decoder/activation"))
    x = g.norm(x, "decoder/layer_norm")
    x = g.op("MatMul", x, g.weight("decoder/projection/weight", True))
    g.op("Add", x, g.weight("decoder/projection/bias"), name="logits")
    outs.insert(0, vi("logits", F, ["batch", 1, weights["decoder/projection/weight"].shape[0]]))
    decoder = g.model(ins, outs)
    config = {"model_type": "quickmt", "d_model": dim, "decoder_layers": dec_layers, "decoder_attention_heads": heads,
              "start_from_zero_embedding": bool(scalar("decoder/start_from_zero_embedding")), "max_length": 256}
    return encoder, decoder, config


def quantize(model):
    """Weights to int8: a quarter of the size and about twice as fast on a phone."""
    from onnxruntime.quantization import QuantType, quantize_dynamic
    with tempfile.TemporaryDirectory() as d:
        a, b = os.path.join(d, "a.onnx"), os.path.join(d, "b.onnx")
        onnx.save(model, a)
        quantize_dynamic(a, b, weight_type=QuantType.QInt8, per_channel=True, op_types_to_quantize=["MatMul", "Gather"])
        with open(b, "rb") as f:
            return f.read()


def check(files):
    """Runs the finished pack for a few words, so a broken conversion never reaches a phone."""
    import json

    import onnxruntime as ort
    enc, dec = (ort.InferenceSession(files[n], providers=["CPUExecutionProvider"]) for n in ("encoder.onnx", "decoder.onnx"))
    cfg, target = json.loads(files["config.json"]), json.loads(files["target_vocab.json"])
    source = json.loads(files["source_vocab.json"])
    ids = np.array([[i for i, w in enumerate(source) if len(w) > 4 and w.startswith("\u2581")][:6]], np.int64)
    mask = np.ones_like(ids)
    out = dict(zip([o.name for o in enc.get_outputs()], enc.run(None, {"input_ids": ids, "attention_mask": mask})))
    feeds = {k: v for k, v in out.items() if k.startswith("cross.")}
    heads = cfg["decoder_attention_heads"]
    past = {i.name: np.zeros((1, heads, 0, cfg["d_model"] // heads), np.float32) for i in dec.get_inputs() if i.name.startswith("past")}
    token, said = target.index("<s>"), []
    for step in range(12):
        r = dict(zip([o.name for o in dec.get_outputs()], dec.run(None, {
            "input_ids": np.array([[token]]), "position": np.array([step]), "encoder_attention_mask": mask, **feeds, **past})))
        past = {k.replace("present", "past_key_values"): v for k, v in r.items() if k.startswith("present")}
        token = int(r["logits"][0, -1].argmax())
        if target[token] == "</s>":
            break
        said.append(target[token])
    if len(set(said)) < 2 or not np.isfinite(r["logits"]).all():
        raise ValueError(f"the converted model does not work: {said}")
    print("  check:", " ".join(source[i] for i in ids[0]), "->", " ".join(said))
