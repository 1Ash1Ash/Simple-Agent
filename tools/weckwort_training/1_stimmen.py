# Spricht kurze Clips mit vielen künstlichen Stimmen: 1_stimmen.py NUMMER ANZAHL (Aufteilung auf Prozessorkerne)
import sherpa_onnx as s,numpy as np,glob,sys,os,random,time,wave
W,NW=int(sys.argv[1]),int(sys.argv[2]); random.seed(100+W); rng=np.random.default_rng(W)
def T(n,f=None):
    d=glob.glob(f"{n}")[0]; f=f or [x for x in glob.glob(d+"/*.onnx")][0]
    return s.OfflineTts(s.OfflineTtsConfig(model=s.OfflineTtsModelConfig(vits=s.OfflineTtsVitsModelConfig(model=f,tokens=d+"/tokens.txt",data_dir=d+"/espeak-ng-data"),num_threads=1)))
L=[]
for n in ("tts/vits-piper-en_US-libritts_r-medium","tts/vits-piper-en_GB-vctk-medium"):
    t=T(n,n+"/de.onnx"); N=t.num_speakers; cut=int(N*.88); L.append((n[-20:-7],t,N,cut))
DE=[("ramona","tts/vits-piper-de_DE-ramona-low",0),("karlsson","tts/vits-piper-de_DE-karlsson-low",0),("pavoque","tts/vits-piper-de_DE-pavoque-low",0),("thoremo","tts/vits-piper-de_DE-thorsten_emotional-medium",0),("eva","tts/vits-piper-de_DE-eva_k-x_low",1),("kerstin","tts/vits-piper-de_DE-kerstin-low",1)]
DE=[(a,T(p),h) for a,p,h in DE]
AEHN="Kommentar|Kompost|Komponist|Komm mal her|Komm mal rüber|Butter|Kutter|kaputter|Reporter|Computa|Kompass|Kommt er|Kommt er wieder|Komplett|Kompliment|kompakter|Konferenz|Konditor|Beta|Futter|Mutter|Commander|Kommode|Komet|Punkte|Kommissar|Kompromiss|Jupiter|Geputzter|Vermuter|Com|Pute|Stuttgart|Trompeter|unkomplizierter|und guter|ein guter|Konto|bekomme|Tut er|Kommunikation".split("|")
KURZ="Jacke|Januar|Jahr|Jetzt|Jana|Jan|Jaguar|Na|Nah|Da|Ah|Aha|Haha|Wa|Papa|Mama|Nee|Nie|Neu|Neun|Rein|Kein|Mein|Dein|Sein|Wein|Bein|Stein|Eins|Einer|Nadel|Genau das|Hallo|Hey|Tja|Pause|Danke|Was|Wie bitte|Moment|Warte|Vielleicht|Weiß nicht|Egal|Morgen|Tschüss|Gleich|Fein|Klein|Allein|Schrein|Nur|Nun|Nase|Jammer|Jäger|Jeder|Ja nein|Und|Oder|Äh|Hm|Hä|So|Also|Gut".split("|")
FREI="Mach mal das Fenster zu|Hast du schon gegessen|Wir treffen uns morgen um acht|Das kann ich mir nicht vorstellen|Wo ist denn meine Brille|Die Kinder spielen im Garten|Ich komme gleich nach Hause|Schalte bitte den Fernseher aus|Das Essen ist gleich fertig|Hast du den Schlüssel gesehen|Der Zug hat wieder Verspätung|Was machst du heute Abend|Stell das bitte auf den Tisch|Ich habe keine Lust mehr|Wie war dein Tag|Bring bitte den Müll raus|Gib mir mal das Salz|Wir müssen noch einkaufen gehen|Das war ein guter Film|Kannst du mir kurz helfen".split("|")
FOLGE="stell einen Timer auf zehn Minuten|mach die Taschenlampe an|weck mich um sieben|öffne Spotify|wie spät ist es|nächstes Lied|mach lauter|was steht morgen an|navigiere nach Hause".split("|")
POS={"computer":["Computer.","Computer!","Computer?","Computer"],"ja":["Ja.","Ja!","Ja","Ja, bitte.","Ja, mach das.","Jaa."],"nein":["Nein.","Nein!","Nein","Nein, danke.","Nein, lass das.","Nee."]}
out={}; 
def sprich(t,x,sid,sp):
    g=t.generate(x,sid=sid,speed=sp); q=np.array(g.samples,np.float32)
    if len(q)<800: return None
    m=int(len(q)*16000/g.sample_rate); q=np.interp(np.linspace(0,len(q)-1,m),np.arange(len(q)),q)
    e=np.convolve(np.abs(q),np.ones(160)/160,"same"); i=np.where(e>max(e.max()*.04,.002))[0]
    if len(i)<800: return None
    return (np.clip(q[i[0]:i[-1]+1]/max(np.abs(q).max(),.01)*.7,-1,1)*32767).astype(np.int16)
def tu(key,t,sid,held):
    sp=lambda:float(rng.uniform(.8,1.3))
    for c,v in POS.items():
        for x in ([random.choice(v[:3])]+[random.choice(v)]): add(c,held,key,x,sprich(t,x,sid,sp()))
    for x in [random.choice(AEHN) for _ in range(3)]: add("aehn",held,key,x,sprich(t,x+".",sid,sp()))
    for x in [random.choice(KURZ) for _ in range(4)]: add("kurz",held,key,x,sprich(t,x+".",sid,sp()))
    x=random.choice(FREI); add("frei",held,key,x,sprich(t,x+".",sid,sp()))
    x=random.choice(FOLGE); add("folge",held,key,x,sprich(t,x+".",sid,sp()))
D=[]
def add(c,h,k,x,a):
    if a is not None: D.append((c,h,k,x,a))
jobs=[]
for n,t,N,cut in L:
    for sid in range(N): jobs.append((f"{n}{sid}",t,sid,int(sid>=cut)))
for r in range(25):
    for n,t,h in DE: jobs.append((f"{n}",t,r%max(1,t.num_speakers),h))
random.Random(5).shuffle(jobs); jobs=jobs[W::NW]; t0=time.time()
for i,j in enumerate(jobs):
    tu(*j)
    if i%20==0: print(i,len(jobs),len(D),round(time.time()-t0),flush=True)
import pickle; pickle.dump(D,open(f"clips{W}.pkl","wb")); print("fertig",len(D))
