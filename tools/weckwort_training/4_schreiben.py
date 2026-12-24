"""Schreibt netz.npz als worte.onnx: Eingang [1,16,96], Ausgang [1,3] = Computer, Ja, Nein."""
import numpy as np, onnx, sys
from onnx import helper as h, numpy_helper as n, TensorProto as T
z=np.load("netz.npz"); P=[z[f"arr_{i}"].astype(np.float32) for i in range(6)]; mu,sd=z["mu"],z["sd"]
W=P[0]/sd[:,None]; b=P[1]-mu@W  # Normierung in die erste Schicht ziehen
I=[n.from_array(np.asarray(a,np.float32),k) for k,a in (("w1",W),("b1",b),("w2",P[2]),("b2",P[3]),("w3",P[4]),("b3",P[5]))]
N=[h.make_node("Flatten",["x"],["f"])]
for i,(e,a) in enumerate((("f","r1"),("r1","r2"),("r2","y")),1): N+=[h.make_node("Gemm",[e,f"w{i}",f"b{i}"],[f"g{i}"]),h.make_node("Sigmoid" if i==3 else "Relu",[f"g{i}"],[a])]
g=h.make_graph(N,"worte",[h.make_tensor_value_info("x",T.FLOAT,[1,16,96])],[h.make_tensor_value_info("y",T.FLOAT,[1,3])],I)
m=h.make_model(g,opset_imports=[h.make_opsetid("",13)]); m.ir_version=8; onnx.checker.check_model(m); onnx.save(m,sys.argv[1])
