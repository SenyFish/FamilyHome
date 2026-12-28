"""Rebuild the packaged weight-only, signed 8-bit model in a staging directory."""
import argparse
import hashlib
from pathlib import Path

import numpy as np
import onnx
from onnx import helper, numpy_helper

SOURCE = "bf30582eb1b012250a35b1a4a80e7dfbcf8485e7bb9de0d95efbbeef0e4ad86d"
EXPECTED = "4bb64f490f82c4af744e913810d8c7c7f7a3209cc11bd649874ccbd23b6bebd0"


def sha256(path):
    with path.open('rb') as data:
        digest = hashlib.sha256()
        for blob in iter(lambda: data.read(1 << 20), b""):
            digest.update(blob)
        return digest.hexdigest()


def main():
    arg = argparse.ArgumentParser(description=__doc__)
    arg.add_argument("original", type=Path)
    arg.add_argument("output", type=Path)
    args = arg.parse_args()
    if sha256(args.original) != SOURCE:
        raise ValueError("Use model.onnx from the documented MeloTTS ZH_EN release")
    if args.output.exists():
        raise FileExistsError(args.output)

    model = onnx.load(str(args.original))
    old_nodes = list(model.graph.node)
    weights = {node.input[1]: node.op_type for node in old_nodes
               if node.op_type in {"Conv", "ConvTranspose", "MatMul"} and len(node.input) > 1}
    initializers, dequantizers = [], []
    for item in model.graph.initializer:
        if item.name not in weights or item.data_type != onnx.TensorProto.FLOAT or len(item.raw_data) < 256:
            initializers.append(item)
            continue
        x = numpy_helper.to_array(item)
        axis = 1 if weights[item.name] == "ConvTranspose" else 0
        maximum = np.max(np.abs(x), axis=tuple(i for i in range(x.ndim) if i != axis))
        scale = np.maximum(maximum, 1e-8) / 127.
        shape = [1] * x.ndim
        shape[axis] = -1
        integer = np.round(x / scale.reshape(shape)).clip(-127, 127).astype(np.int8)
        names = [item.name + "__" + suffix for suffix in ("raw", "scale", "zero")]
        arrays = (integer, scale.astype(np.float32), np.zeros_like(scale, dtype=np.int8))
        initializers.extend(numpy_helper.from_array(v, name=n) for v, n in zip(arrays, names))
        dequantizers.append(helper.make_node("DequantizeLinear", names, [item.name],
                                              name=item.name + "__DQ", axis=axis))

    if len(dequantizers) != 259:
        raise ValueError("Unexpected weight count")
    del model.graph.node[:]
    model.graph.node.extend(dequantizers + old_nodes)
    del model.graph.initializer[:]
    model.graph.initializer.extend(initializers)
    onnx.checker.check_model(model)
    onnx.save(model, str(args.output))
    if sha256(args.output) != EXPECTED:
        raise ValueError("Rebuilt weight file has different bytes")
    print(f"259 quantized tensors, {args.output.stat().st_size} bytes, SHA-256 {EXPECTED}")


if __name__ == "__main__":
    main()
