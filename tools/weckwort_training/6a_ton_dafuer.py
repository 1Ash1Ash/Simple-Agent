# eva/kerstin: viele Clips, mehrere Ziehungen. Zwei Teile gleichzeitig.
import sys; V=sys.argv[1]; sys.argv=["x","0","4"]
import pickle,numpy as np
q=open("eval2.py").read(); exec(q[q.index("import pickle"):q.index("if not os.path")])
rng=np.random.default_rng(5)
D=[d for k in range(4) for c in ("clips","xclips") for d in pickle.load(open(f"{c}{k}.pkl","rb")) if d[1]==1 and str(d[2]).startswith(V) and d[3]!="Computa"]
R={}
for n,c,z in (("pos","computer",60),("neg","aehn",60)):
    A=[d for d in D if d[0]==c]; A=[A[i] for i in rng.permutation(len(A))[:z]]; print(V,c,len(A),[d[3] for d in A][:6],flush=True)
    for k in ("gut","Bluetooth","dumpf","Laerm","BT+Laerm"): R[n,k]=[merkmale(lage(d[4],k)).astype(np.float16) for d in A]
pickle.dump(R,open(f"einv_{V}.pkl","wb"))
