# Hilft das Modell der Spracherkennung wirklich? 5_nutzen.py 0 4
import pickle,numpy as np,sys,sherpa_onnx as so
from concurrent.futures import ThreadPoolExecutor as TP
S=pickle.load(open("test_werte.pkl","rb")); K=[];Y=[];I=[]
for w in range(4):
    a=pickle.load(open(f"m_test{w}.pkl","rb")); Y+=a[1];K+=a[2];I+=a[3]
h=sum(len(s) for s,k in zip(S,K) if k=="echt")*.08/3600
tx=dict()
for l in open("fleurs/de_de/test.tsv") if __import__("os").path.exists("fleurs/de_de/test.tsv") else []: p=l.split("\t"); tx[p[1]]=p[2]
for th in (.7,.8,.9,.95,.98):
    m=[(i[0],int(np.argmax(s[:,0]>=th))*.08) for s,k,i in zip(S,K,I) if k=="echt" and s[:,0].max()>=th]
    print(th,"Dateien mit Alarm",len(m),"davon in den ersten 2,5 s",sum(t<2.5 for _,t in m),f"in {h:.2f} h |",[ (f.split('/')[-1][:8],round(t,1),tx.get(f.split('/')[-1],'')[:60]) for f,t in m][:6])
A="../../app/src/main/assets/modelle/hoeren/"
r=so.OnlineRecognizer.from_transducer(tokens=A+"tokens.txt",encoder=A+"encoder.onnx",decoder=A+"decoder.onnx",joiner=A+"joiner.onnx",num_threads=1,model_type="zipformer2")
def lev(a,b):
    d=list(range(len(b)+1))
    for i,x in enumerate(a,1):
        n=[i]
        for j,y in enumerate(b,1): n.append(min(d[j]+1,n[-1]+1,d[j-1]+(x!=y)))
        d=n
    return d[-1]
kl=lambda w:"".join(c for c in w.lower() if c.isalnum()).replace("k","c")
def wort(t): 
    a=[kl(x) for x in t.split()]; A2={"hey","hei","hallo","oc","ocay","he","hi","du","ey","ja"}
    return any(lev(a[i],"computer")<=2 or (len(a[i])>=5 and "computer".startswith(a[i])) for i in range(min(3,len(a))) if all(x in A2 for x in a[:i]))
import importlib,onnxruntime as o
merk=importlib.import_module("2_merkmale"); n=o.InferenceSession("../../app/src/main/assets/worte.onnx")
rng=np.random.default_rng(3)
D=[d for w in range(4) for d in pickle.load(open(f"clips{w}.pkl","rb")) if d[0]=="computer" and d[1]==1]
fo=[d for w in range(4) for d in pickle.load(open(f"clips{w}.pkl","rb")) if d[0]=="folge" and d[1]==1]; by={}
for d in fo: by.setdefault(d[2],[]).append(d)
de=[d for d in D if d[2] in("eva","kerstin")][:60]; an=[d for d in D if d[2] not in("eva","kerstin")][:100]
def tu(d):
    a=np.concatenate([np.zeros(16000),d[4]/32768,np.zeros(4800),by[d[2]][0][4]/32768 if d[2] in by else np.zeros(1),np.zeros(12000)]); a=a+rng.normal(size=len(a))*.004
    s=r.create_stream(); s.accept_waveform(16000,a.astype(np.float32))
    while r.is_ready(s): r.decode_stream(s)
    m=np.vstack([np.zeros((15,96),np.float32),merk.merkmale(a)]); z=np.array([n.run(None,{"x":m[j:j+16][None].astype(np.float32)})[0][0] for j in range(5,len(m)-15)])
    return wort(r.get_result(s)),z[:int((len(d[4])+16000)/1280)+6-5,0].max()
for na,L in (("neue deutsche Stimmen",de),("andere neue Stimmen",an)):
    with TP(4) as p: R=list(p.map(tu,L))
    t=np.array([a for a,_ in R]); z=np.array([b for _,b in R])
    print(na,len(L),"nur Spracherkennung",t.mean().round(3),*(f"| mit Modell {th}: {(t|(z>=th)).mean():.3f}" for th in(.7,.8,.9,.95,.98)))
