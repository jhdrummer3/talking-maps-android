import sys, re, subprocess, xml.etree.ElementTree as ET
def dump():
    subprocess.run(["adb","shell","uiautomator","dump","/sdcard/ui.xml"],capture_output=True)
    x=subprocess.run(["adb","exec-out","cat","/sdcard/ui.xml"],capture_output=True).stdout
    return ET.fromstring(x)
def nodes():
    return [n for n in dump().iter("node")]
def show():
    for n in nodes():
        t=n.get("text") or n.get("content-desc")
        if t: print(f'[{n.get("class").split(".")[-1]}{" click" if n.get("clickable")=="true" else ""}] {t[:150]}')
def tap(label, exact=False):
    for n in nodes():
        t=(n.get("text") or n.get("content-desc") or "")
        if (t==label) if exact else t.startswith(label):
            b=list(map(int,re.findall(r"\d+",n.get("bounds"))))
            subprocess.run(["adb","shell","input","tap",str((b[0]+b[2])//2),str((b[1]+b[3])//2)])
            return True
    print("NOT FOUND:",label); return False
cmd=sys.argv[1]
if cmd=="show": show()
elif cmd=="tap": tap(sys.argv[2], len(sys.argv)>3)
