import sys,subprocess,re
def tree(f):
    out=subprocess.run(['aapt2','dump','xmltree','--file','AndroidManifest.xml',f],capture_output=True,text=True).stdout.splitlines()
    root=[-1,'root',[],[]]; st=[root]
    for l in out:
        ind=len(l)-len(l.lstrip()); s=l.strip()
        if s.startswith('E:'):
            n=[ind,s.split()[1],[],[]]
            while st[-1][0]>=ind: st.pop()
            st[-1][3].append(n); st.append(n)
        elif s.startswith('A:'):
            m=re.match(r'A: (?:http\S*?android:)?([\w]+)(?:\(\S+\))?=(.*)',s)
            v=re.sub(r' \(Raw:.*','',m.group(2)); st[-1][2].append((m.group(1),v))
    return root
def filters(n,out):
    for c in n[3]:
        if c[1]=='intent-filter':
            k=[(x[1],tuple(sorted(x[2]))) for x in c[3]]
            has=lambda t,v:any(x[0]==t and ('name','"%s"'%v) in x[1] for x in k)
            if has('action','android.intent.action.VIEW') and has('category','android.intent.category.BROWSABLE') and any(x[0]=='data' and any(a=='scheme' for a,_ in x[1]) for x in k) and not any(a=='mimeType' for x in k for a,_ in x[1]):
                if not has('category','android.intent.category.DEFAULT'): k.append(('category',(('name','"android.intent.category.DEFAULT"'),)))
                out.add(tuple(k))
        filters(c,out)
    return out
a,b=filters(tree(sys.argv[1]),set()),filters(tree(sys.argv[2]),set())
print(' links identical to the original:',a==b,len(a),len(b)); 
if a!=b: print(' missing',list(a-b)[:2],' extra',list(b-a)[:2])
