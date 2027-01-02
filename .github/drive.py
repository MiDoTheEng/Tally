import subprocess as sp, re, time, glob, traceback
def sh(c): return sp.run(["adb","shell",c],capture_output=True,text=True).stdout
def dump():
    sh("uiautomator dump /sdcard/u.xml"); return sh("cat /sdcard/u.xml").replace("&amp;","&")
def find(t,n=6):
    for _ in range(n):
        for x in re.findall(r"<node[^>]*>",dump()):
            m=re.search(r' text="([^"]*)"',x).group(1); d=re.search(r'content-desc="([^"]*)"',x).group(1)
            if t in m or t==d:
                a=list(map(int,re.search(r'bounds="\[(-?\d+),(-?\d+)\]\[(-?\d+),(-?\d+)\]"',x).groups())); return (a[0]+a[2])//2,(a[1]+a[3])//2
        time.sleep(1)
    print("NOT FOUND",t); LOST.append(t); return None
LOST=[]
def tap(t,wait=2,n=6):
    p=find(t,n)
    if p: sh(f"input tap {p[0]} {p[1]}")
    time.sleep(wait); return p
def shot(n): open(f"out/{n}.png","wb").write(sp.run(["adb","exec-out","screencap","-p"],capture_output=True).stdout)
def back(w=2): sh("input keyevent 4"); time.sleep(w)
def swipe(): sh("input swipe 540 1800 540 600 400"); time.sleep(1.5)
def end(P):
    open("out/log.txt","w").write("LOST %s\n"%LOST+sh("logcat -d -b crash")+"\npid "+sh(f"pidof {P}"))
P="com.midotheeng.tally"
def rec(n,act,sec=8):
    r=sp.Popen(["adb","shell",f"screenrecord --time-limit {sec} --size 540x1200 /sdcard/{n}.mp4"]); time.sleep(1.5); act(); r.wait(); time.sleep(1)
    sp.run(["adb","pull",f"/sdcard/{n}.mp4",f"out/{n}.mp4"])
    sp.run(["ffmpeg","-v","error","-y","-i",f"out/{n}.mp4","-vf","fps=6,scale=216:-1,tile=12x4","-frames:v","1",f"out/{n}.png"])
def sms(t): print(sp.run(["adb","emu","sms","send","ADCB",t],capture_output=True,text=True))
try:
    sp.run(["adb","install","-r","app/build/outputs/apk/release/app-release.apk"])
    sh("settings put global hide_error_dialogs 1"); sh(f"cmd notification allow_listener {P}/{P}.SpendListener"); sh("logcat -c")
    sh("pm grant com.google.android.apps.messaging android.permission.POST_NOTIFICATIONS")
    sh(f"am start -n {P}/.MainActivity"); time.sleep(25)
    for _ in range(3):
        if "responding" in dump(): tap("Close app",6,1)
    sh(f"am start -n {P}/.MainActivity"); time.sleep(3); shot("01-tip")
    sh(f"appops set {P} SYSTEM_ALERT_WINDOW allow"); sh("input keyevent 3"); time.sleep(2); sh(f"am start -n {P}/.MainActivity"); time.sleep(3); shot("02-allowed")
    tap("Plan"); 
    for _ in range(5): swipe()
    shot("03-plan"); p=find("Try it"); rec("10-try",lambda: sh(f"input tap {p[0]} {p[1]}"))
    sh("am start -a android.settings.SETTINGS"); time.sleep(4)
    rec("11-sms",lambda: sms("Purchase of AED 86.25 at CARREFOUR on 02/01/2027. Avl Bal AED 1,000.00"),12)
    # locked phone: shown after unlock
    sh("input keyevent 26"); time.sleep(3); sms("Purchase of AED 120.00 at ADNOC on 02/01/2027. Avl Bal AED 880.00"); time.sleep(5)
    sh("input keyevent 224"); time.sleep(1); rec("12-unlock",lambda: sh("wm dismiss-keyguard"),8)
    sh(f"am start -n {P}/.MainActivity"); time.sleep(3)
    for _ in range(5): sh("input swipe 540 700 540 2000 300"); time.sleep(.3)
    tap("Home"); shot("04-home"); tap("Add"); f=find("Amount (AED)"); sh(f"input tap {f[0]} {f[1]}"); time.sleep(1); sh("input text 245"); sh("input keyevent 4"); time.sleep(2)
    p=find("Save"); rec("13-manual",lambda: sh(f"input tap {p[0]} {p[1]}"))
    open("out/win.txt","w").write(sh("dumpsys window windows | grep -i 'payment card'"))
except Exception: traceback.print_exc(); shot("99-stuck")
end(P)
