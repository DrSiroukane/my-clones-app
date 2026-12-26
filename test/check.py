import sys,zipfile,struct,re,subprocess
def dexstrings(d):
    n,o=struct.unpack_from('<II',d,56); out=[]
    for i in range(n):
        p,=struct.unpack_from('<I',d,o+4*i)
        while d[p]&0x80:p+=1
        p+=1; e=d.index(b'\0',p); out.append(d[p:e])
    return out
def key(b):
    u=[];i=0
    while i<len(b):
        a=b[i]
        if a<0x80:u.append(a);i+=1
        elif a<0xe0:u.append((a&0x1f)<<6|b[i+1]&0x3f);i+=2
        else:u.append((a&15)<<12|(b[i+1]&63)<<6|b[i+2]&63);i+=3
    return u
def check(orig,clone,verbose=True):
    A,B=zipfile.ZipFile(orig),zipfile.ZipFile(clone)
    assert B.testzip() is None
    an={n for n in A.namelist() if not re.match(r'META-INF/([^/]+\.(SF|RSA|DSA|EC)|MANIFEST\.MF)$|stamp-cert',n)}
    assert an==set(B.namelist()),(an^set(B.namelist()))
    diff=[n for n in sorted(an) if A.read(n)!=B.read(n)]
    print(' changed files:',[d for d in diff][:14],len(diff))
    for n in sorted(an):
        if re.match(r'classes\d*\.dex$',n):
            s,t=dexstrings(A.read(n)),dexstrings(B.read(n))
            ks=[key(x) for x in t]
            assert all(ks[i]<ks[i+1] for i in range(len(ks)-1)),n+' unsorted'
            for x,y in zip(s,t):
                if x!=y and verbose: print('  ',n,x.decode(),'->',y.decode())
check(sys.argv[1],sys.argv[2])
def man(f): return subprocess.run(['aapt2','dump','xmltree','--file','AndroidManifest.xml',f],capture_output=True,text=True).stdout.splitlines()
import difflib
for l in difflib.unified_diff(man(sys.argv[1]),man(sys.argv[2]),n=0,lineterm=''):
    if l[0] in '+-' and not l.startswith(('---','+++')): print('  ',l[:1],re.sub(r'http://schemas.android.com/apk/res/android:|\(Raw.*','',l[1:].strip()))
