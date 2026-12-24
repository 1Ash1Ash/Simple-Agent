"""Trainiert und misst das Netz. Aufruf ohne Angaben, schreibt netz.npz."""
import numpy as np,pickle,sys,time
rng=np.random.default_rng(1)
def lade(n): 
    R=[[],[],[],[]]
    for w in range(4):
        for a,b in zip(R,pickle.load(open(f"m_{n}{w}.pkl","rb"))): a+=b
    return R
def fenster(X,Y,K,neg):
    fx,fy=[],[]
    for m,l,k in zip(X,Y,K):
        m=np.vstack([np.zeros((15,96),np.float32),m.astype(np.float32)]); L=len(l); pos=(l==1).any(1)
        i=np.arange(5,L); w=pos[i]|(rng.random(len(i))<neg.get(k,.35))|((l[i]==-1).any(1)&(rng.random(len(i))<.5))
        for j in i[w]: fx.append(m[j:j+16].astype(np.float16)); fy.append(l[j])
    return np.stack(fx),np.stack(fy)
X,Y,K,I=lade("train"); print(len(X),{k:K.count(k) for k in set(K)})
fx,fy=fenster(X,Y,K,dict(echt=1.,aehn=.7,kurz=.7)); print(fx.shape,(fy==1).sum(0))
Tx,Ty,Tk,Ti=lade("test")
F=fx.reshape(len(fx),-1); mu=F[::7].astype(np.float32).mean(0); sd=F[::7].astype(np.float32).std(0)+1e-3
G=[1536,int(sys.argv[1]) if len(sys.argv)>1 else 96,32,3]
P=[]; 
for a,b in zip(G,G[1:]): P+=[rng.normal(size=(a,b)).astype(np.float32)*np.sqrt(2/a),np.zeros(b,np.float32)]
P[-1][:]=-4
M=[np.zeros_like(p) for p in P]; V=[np.zeros_like(p) for p in P]; EP=14; bs=512; n=len(F); st=0; t0=time.time(); ges=EP*n//bs
def vor(x,P): 
    h1=np.maximum(x@P[0]+P[1],0); h2=np.maximum(h1@P[2]+P[3],0); return h1,h2,h2@P[4]+P[5]
sig=lambda z:1/(1+np.exp(-np.clip(z,-30,30)))
hart=np.ones(n,np.float32)
for ep in range(EP):
    idx=rng.permutation(n) if ep<4 else rng.choice(n,n,p=hart/hart.sum())
    for i in range(0,n-bs,bs):
        j=idx[i:i+bs]; x=(F[j].astype(np.float32)-mu)/sd; x+=rng.normal(size=x.shape).astype(np.float32)*.15; y=fy[j]
        d=(rng.random((bs,G[1]))>.3)/.7
        h1=np.maximum(x@P[0]+P[1],0)*d; h2=np.maximum(h1@P[2]+P[3],0); p=sig(h2@P[4]+P[5])
        w=(y>=0)*np.where(y==1,3.,1.5); g=((p-(y==1))*w/bs).astype(np.float32)
        g2=(g@P[4].T)*(h2>0); g1=(g2@P[2].T)*(h1>0)*d
        gr=[x.T@g1,g1.sum(0),h1.T@g2,g2.sum(0),h2.T@g,g.sum(0)]; st+=1; lr=1.5e-3*.5*(1+np.cos(np.pi*min(1,st/ges)))+1e-6
        for k,(p_,q) in enumerate(zip(P,gr)):
            q=q.astype(np.float32)+(3e-4*p_ if p_.ndim==2 else 0); M[k]=.9*M[k]+.1*q; V[k]=.999*V[k]+.001*q*q
            p_-=lr*(M[k]/(1-.9**st))/(np.sqrt(V[k]/(1-.999**st))+1e-8)
    z=np.concatenate([sig(vor((F[i:i+8192].astype(np.float32)-mu)/sd,P)[2]) for i in range(0,n,8192)])
    fehl=np.abs(z-(fy==1))*(fy>=0); hart=(.05+fehl.max(1)).astype(np.float64)
    print(ep,round(float(-(np.log(np.clip(1-fehl,1e-6,1))).sum(1).mean()),4),round(time.time()-t0),flush=True)
np.savez("netz.npz",*P,mu=mu,sd=sd)
def werte(m):
    m=np.vstack([np.zeros((15,96),np.float32),m.astype(np.float32)]); L=len(m)-15
    return sig(vor((np.stack([m[j:j+16].ravel() for j in range(L)])-mu)/sd,P)[2])*(np.arange(L)>=5)[:,None]
S=[werte(m) for m in Tx]; pickle.dump(S,open("test_werte.pkl","wb"))
h=sum(len(m) for m,k in zip(Tx,Tk) if k=="echt")*.08/3600; print("echte Sprache",round(h,2),"h")
for c,na in enumerate(("computer","ja","nein")):
  for th in (.3,.5,.7,.8,.9,.95):
    pz=[(s[:,c].max()>=th,i) for s,k,l,i in zip(S,Tk,Ty,Ti) if k==na and (l[:,c]==1).any()]
    fe=sum(int(((s[1:,c]>=th)&(s[:-1,c]<th)).sum()) for s,k in zip(S,Tk) if k=="echt")
    r=" ".join(f"{q}:{sum(s[:,c].max()>=th for s,k in zip(S,Tk) if k==q)}/{Tk.count(q)}" for q in ("computer","ja","nein","aehn","kurz","frei","folge") if q!=na)
    de=[a for a,i in pz if i[0] in("eva","kerstin")]
    print(na,th,f"erkannt {np.mean([a for a,_ in pz]):.3f} ({len(pz)}) | neue deutsche Stimmen {np.mean(de):.2f} ({len(de)}) | Fehlalarm {fe/h:.2f}/h |",r)
