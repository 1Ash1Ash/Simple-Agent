import pickle,numpy as np,glob,sys
z=np.load("netz_neu.npz"); P=[z[f"arr_{i}"] for i in range(6)]
def lauf(m):
    m=np.vstack([np.zeros((15,96),np.float32),m.astype(np.float32)]); L=len(m)-15
    x=(np.stack([m[j:j+16].ravel() for j in range(L)])-z["mu"])/z["sd"]
    h1=np.maximum(x@P[0]+P[1],0); h2=np.maximum(h1@P[2]+P[3],0); g=(h2@P[4]+P[5])[:,0]; g[:5]=-30
    mm=z["mu"].reshape(16,96).mean(0); ss=np.sqrt((z["sd"].reshape(16,96)**2).mean(0)); x=((x*z["sd"]+z["mu"]).reshape(-1,16,96)-mm).__truediv__(ss).reshape(-1,1536)
    n=lambda a:a/(np.linalg.norm(a,axis=1,keepdims=True)+1e-9)
    return g,{"x":n(x).astype(np.float32),"h1":n(h1).astype(np.float32),"h2":n(h2).astype(np.float32)}
R={}
for f in glob.glob("ein[0-3].pkl"): R.update(pickle.load(open(f,"rb")))
E=[m for w in range(4) for m,kk in (lambda r:zip(r[0],r[2]))(pickle.load(open(f"m_test{w}.pkl","rb"))) if kk=="echt"]
h=sum(map(len,E))*.08/3600; EL=[lauf(m) for m in E]; 
print(len(R),"Stimmen",round(h,2),"h")
K=("gut","Bluetooth","dumpf","Laerm","BT+Laerm"); lo=lambda p:np.log(p/(1-p)); N0=5

rng=np.random.default_rng(3); art="x"
def tmpl(ms,versatz):
    T=[]
    for m in ms:
        g,s=lauf(m); j=int(g.argmax())
        T+=[s[art][min(j+o,len(g)-1)] for o in versatz]
    return np.array(T)
def simf(T,top): return lambda s:np.sort(s[art]@T.T,axis=1)[:,-top:].mean(1)
V={}
for f in ("eva","kerstin"):
    r=pickle.load(open(f"einv_{f}.pkl","rb")); V[f]={kk:[lauf(m) for m in x] for kk,x in r.items()}; V[f]["roh"]=r
def pr(name,gs,fs):  # gs: Liste (pos je k, neg je k, sim)
    pass
rate=lambda pq,f: np.mean([bool(f(g,s).any()) for g,s in pq])
def bewerte(ziehungen):
    # ziehungen: (pos{k:[(g,s)]}, neg{k:..}, T)
    print("%-22s"%"Regel"," ".join(f"{k:>12}" for k in K)," Fehl/h")
    top=2; vor=[]
    for pos,neg,T in ziehungen:
        f=simf(T,top); vor.append(({k:[(g,f(s)) for g,s in pos[k]] for k in K},{k:[(g,f(s)) for g,s in neg[k]] for k in K},[f(s) for g,s in EL]))
    for n,reg in (("bisher",lambda g,s:g>=lo(.9)),("p.005 c.5",lambda g,s:(g>=lo(.9))|((g>=lo(.005))&(s>.5))),("beides",lambda g,s:(g>=lo(.9))|((g>=lo(.005))&(s>.5))|((g>=lo(.05))&(s>.45)))):
        z=[]
        for k in K: z.append(f"{np.mean([rate(P[k],reg) for P,_,_ in vor]):.0%}/{np.mean([rate(Q[k],reg) for _,Q,_ in vor]):.0%}")
        fa=np.mean([sum(int((lambda b:(b[1:]&~b[:-1]).sum())(reg(g,s))) for (g,_),s in zip(EL,S))/h for _,_,S in vor])
        print(f"{n:22s}"," ".join(f"{x:>12}" for x in z),f"  {fa:.1f}",flush=True)
for f in V:
    for ein,NN in (("gut",6),("Laerm",6),("gut",12)):
        if NN==6: print(f,ein,"Spitze beim Einsprechen",[round(1/(1+np.exp(-x)),4) for x in np.percentile([g.max() for g,_ in V[f]["pos",ein]],[2,5,10,25])],"andere Wörter",[round(1/(1+np.exp(-x)),4) for x in np.percentile([g.max() for g,_ in V[f]["neg",ein]],[25,50,75,95])])
        Z=[]
        for _ in range(3):
            w=rng.permutation(len(V[f]["roh"]["pos",ein])); a,b=w[:NN],w[NN:]
            Z.append(({k:[V[f]["pos",k][i] for i in b] for k in K},{k:V[f]["neg",k] for k in K},tmpl([V[f]["roh"]["pos",ein][i] for i in a],(0,1,2))))
        print("=====",f,"eingesprochen:",ein,NN); bewerte(Z)
if 1:
    Z=[]
    for v in list(R)[1:125:8]:
        r=R[v]; Z.append(({k:[lauf(m) for m in r[k][0][5:]] for k in K},{k:[lauf(m) for m in r[k][1]] for k in K},tmpl(r["gut"][0][:5],(0,1,2))))
    print("===== viele Stimmen",len(Z)); bewerte(Z)
