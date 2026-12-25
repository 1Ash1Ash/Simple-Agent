# Wie 2_merkmale.py, nur für das Training und mit schlechten Mikrofonen: Bluetooth, dumpf, laut. Ersetzt m_train*.pkl. Aufruf: NUMMER 4
import numpy as np,pickle,onnxruntime as o,sys,glob,wave,time,random
W,NW=int(sys.argv[1]),int(sys.argv[2]); rng=np.random.default_rng(150+W); random.seed(300+W)
q=o.SessionOptions(); q.log_severity_level=3; q.intra_op_num_threads=1; q.inter_op_num_threads=1
M,E=[o.InferenceSession("modelle/"+f,q) for f in("melspectrogram.onnx","embedding_model.onnx")]; mi,ei=M.get_inputs()[0].name,E.get_inputs()[0].name
def merkmale(a):  # a: float -1..1 -> je 80 ms ein Vektor, wie im Strom
    n=len(a)//1280; x=np.concatenate([np.zeros(480),a[:n*1280]]).astype(np.float32)*32767
    m=M.run(None,{mi:x[None]})[0].reshape(-1,32)/10+2; m=np.vstack([np.ones((76,32),np.float32),m])
    w=np.stack([m[8*(k+1):8*(k+1)+76] for k in range(n)]).astype(np.float32)
    return np.concatenate([E.run(None,{ei:w[i:i+64,:,:,None]})[0].reshape(-1,96) for i in range(0,n,64)])
def lies(f):
    b=open(f,"rb").read(); fm=np.frombuffer(b[20:22],np.uint16)[0]; i=b.index(b"data"); n=int.from_bytes(b[i+4:i+8],"little"); assert int.from_bytes(b[24:28],"little")==16000
    r=b[i+8:i+8+n]; return (np.frombuffer(r[:len(r)//4*4],np.float32)*32767).clip(-32768,32767).astype(np.int16) if fm==3 or b[34]==32 else np.frombuffer(r[:len(r)//2*2],np.int16)
if __name__=="__main__":
    F=sorted(glob.glob("fleurs/de_de/audio/dev/*.wav")+glob.glob("fleurs/de_de/audio/train/*.wav")); Ft=sorted(glob.glob("fleurs/de_de/audio/test/*.wav"))
    D=sum((pickle.load(open(f"{c}{k}.pkl","rb")) for k in range(4) for c in ("clips",)),[]); D=[d for d in D if d[0] not in("ja",)]
    fl=[]
    for f in F: 
        try: fl.append(lies(f).astype(np.float32)/32768)
        except Exception: pass
    by=lambda h,cs:[d for d in D if d[1]==h and d[0] in cs]
    def farbe(n):
        x=rng.normal(size=n)
        if rng.random()<.6: # rosa/braun
            X=np.fft.rfft(x); f=np.arange(len(X))+20.; x=np.fft.irfft(X/f**rng.uniform(.3,1.),n)
        return x/ (x.std()+1e-9)
    def raum(a):
        if rng.random()<.5: return a
        t=rng.uniform(.05,.4); n=int(t*16000); ir=rng.normal(size=n)*np.exp(-6*np.arange(n)/n)*rng.uniform(.05,.3); ir[0]=1
        L=len(a)+n; return np.fft.irfft(np.fft.rfft(a,L)*np.fft.rfft(ir,L),L)[:len(a)+n//2]
    def tempo(a):
        s=rng.uniform(.78,1.28); m=int(len(a)/s); return np.interp(np.linspace(0,len(a)-1,m),np.arange(len(a)),a)
    def misch(teile):  # [(clip float, klasse)], Pausen dazwischen; gibt Ton und Wortenden zurück
        a=[np.zeros(int(rng.uniform(.3,1.2)*16000))]; en=[]; n=len(a[0])
        for c,k,p in teile:
            a.append(c); s0=n; n+=len(c); en.append((k,s0,n)); z=np.zeros(int(p*16000)); a.append(z); n+=len(z)
        a=np.concatenate(a+[np.zeros(int(rng.uniform(.4,1.)*16000))]); L=len(a); a=raum(a); a=a[:L]
        a=a/(np.abs(a).max()+1e-9)*10**rng.uniform(-1.4,-.05)
        lvl=np.sqrt((a**2).mean())+1e-9
        g=farbe(L)*lvl*10**(-rng.uniform(0,30)/20)
        if rng.random()<.3:
            b=fl[rng.integers(len(fl))]; b=np.resize(b,L); g=g+b/(b.std()+1e-9)*lvl*10**(-rng.uniform(8,25)/20)
        a=a+g
        w=rng.random()
        if w<.5:
            X=np.fft.rfft(a); f=np.fft.rfftfreq(L,1/16000)+1e-3
            if w<.15: X*=1/(1+(f/rng.uniform(3000,3800))**12)/(1+(rng.uniform(150,350)/f)**8) # Bluetooth, Telefonklang
            else: X*=1/(1+(f/rng.uniform(1300,6000))**4) # dumpf: Tasche, abgedeckt
            a=np.fft.irfft(X,L)
        if rng.random()<.15: a=np.round(a*127)/127 # grobe Übertragung
        return np.clip(a,-1,1),en
    for h,name,wdh in ((0,"train",2),):
        P=[d for i,d in enumerate(by(h,("computer","ja","nein","aehn","kurz","frei","folge"))) if i%NW==W]
        sp={}; 
        for d in by(h,("folge","frei")): sp.setdefault(d[2],[]).append(d)
        X=[];Y=[];K=[];info=[]
        t0=time.time()
        for r in range(wdh):
          for nn,d in enumerate(P):
            if nn%300==0: print(r,nn,len(P),round(time.time()-t0),flush=True)
            c,_,key,x,a=d; a=tempo(a.astype(np.float32)/32767)
            kl={"computer":0,"ja":1,"nein":2}.get(c); 
            if c in("ja","nein") and x.strip(".!").lower() not in ("ja","nein"): kl=-1-kl  # Satz mit ja: weder noch
            if c=="folge" and rng.random()<.5: continue
            teile=[(a,kl,rng.uniform(.0,.35))]
            if c=="computer" and rng.random()<.6 and sp.get(key): f=random.choice(sp[key]); teile.append((tempo(f[4].astype(np.float32)/32767),None,.1))
            if c in("computer","frei","aehn") and rng.random()<.25 and sp.get(key): f=random.choice(sp[key]); teile.insert(0,(tempo(f[4].astype(np.float32)/32767),None,rng.uniform(.05,.6)))
            y,en=misch(teile); m=merkmale(y); L=len(m); lab=np.zeros((L,3),np.int8)
            for k,s0,e in en:
                if k is None: continue
                kk=k if k>=0 else -1-k; t=(np.arange(L)+1)*1280-e
                lab[(t>-4800)&(t<24000) if k>=0 else (t>-(e-s0))&(t<24000),kk]=-1
                if k>=0: lab[(t>=0)&(t<=3840),kk]=1
            X.append(m.astype(np.float16)); Y.append(lab); K.append(c); info.append((key,x))
        # echte Sprache: nur Gegenbeispiele
        if h==0:
            for f in [f for i,f in enumerate(fl) if i%NW==W]:
                m=merkmale(np.clip(f*rng.uniform(.3,2),-1,1)); X.append(m.astype(np.float16)); Y.append(np.zeros((len(m),3),np.int8)); K.append("echt"); info.append(("",""))
        else:
            for i,f in enumerate(Ft):
                if i%NW!=W: continue
                try: a=lies(f).astype(np.float32)/32768
                except Exception: continue
                m=merkmale(a); X.append(m.astype(np.float16)); Y.append(np.zeros((len(m),3),np.int8)); K.append("echt"); info.append((f,""))
        pickle.dump((X,Y,K,info),open(f"m_{name}{W}.pkl","wb")); print(name,len(X),round(time.time()-t0),flush=True)
