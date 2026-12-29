"""Create an isolated launcher and a non-networked UI exercise app. Never installs either."""
from pathlib import Path
from tempfile import TemporaryDirectory
from zipfile import ZipFile
import os
import shutil
import subprocess
import sys

LAB = Path(__file__).resolve().parent
ROOT = LAB.parents[1]
RESULT = ROOT / "build" / "ui-lab"

def replace(path, old, new):
    contents = path.read_text(encoding="utf-8")
    if old not in contents:
        raise ValueError(f"{path.name} no longer contains {old!r}")
    path.write_text(contents.replace(old,new),encoding="utf-8")

def verify_pair(desktop, fixture):
    tools=Path(os.environ["ANDROID_HOME"])/"build-tools/37.0.0"
    for path, package in [(desktop, "cn.home.family.qa"), (fixture, "cn.home.preview.chat")]:
        actual=subprocess.check_output([tools/"aapt2", "dump", "packagename", path],
                                       text=True).strip()
        if actual != package:
            raise ValueError(f"Expected {package}, found {actual} in {path.name}")
        with ZipFile(path) as apk:
            dex=b"".join(apk.read(name) for name in apk.namelist()
                         if name.startswith("classes") and name.endswith(".dex"))
        if any(s in dex for s in (b"com.tencent.mm", b"com[.]tencent[.]mm", b"com/tencent/mm")):
            raise ValueError(f"Production chat target in {path.name}")
        receiver=b"Lcn/home/preview/chat/CallReceiver;"
        activity=b"Lcn/home/preview/chat/plugin/voip/ui/VideoActivity;"
        if path == fixture:
            if receiver not in dex or activity not in dex:
                raise ValueError("Missing offline call fixture")
        elif receiver in dex or b"cn.home.preview.chat" not in dex:
            raise ValueError("Desktop and offline fixture are not isolated")

with TemporaryDirectory(prefix="family-home-test-") as tmp:
    work=Path(tmp)
    desktop=work/"desktop"
    desktop.mkdir()
    for name in ["build.gradle","gradle.properties","settings.gradle","gradlew","gradlew.bat"]:
        shutil.copy2(ROOT/name,desktop)
    shutil.copytree(ROOT/"gradle",desktop/"gradle")
    app=desktop/"app"
    main=app/"src/main"
    shutil.copytree(ROOT/"app/src/main",main)
    shutil.copy2(ROOT/"app/build.gradle",app)
    shutil.copytree(ROOT/"app/libs",app/"libs")
    replace(app/"build.gradle","applicationId = 'cn.home.family'","applicationId = 'cn.home.family.qa'")
    for source in main.rglob("*"):
        if source.suffix in (".java",".xml") and "com.tencent.mm" in source.read_text(encoding="utf-8"):
            replace(source,"com.tencent.mm","cn.home.preview.chat")
    # Keep the explicit Root foreground check restricted to the offline fixture too.
    replace(main/"java/cn/home/family/RootScreen.java","com[.]tencent[.]mm/","cn[.]home[.]preview[.]chat/")
    replace(main/"AndroidManifest.xml","cn.home.family.charging","cn.home.family.qa.charging")
    replace(main/"res/values/values.xml",'name="app_name">家人桌面','name="app_name">测试桌面')
    fixture=work/"fixture"
    shutil.copytree(LAB,fixture,ignore=shutil.ignore_patterns("*.apk","__pycache__"))
    subprocess.run([sys.executable,str(fixture/"build.py")],cwd=fixture,check=True)
    wrapper=["cmd.exe","/c","gradlew.bat"] if os.name=="nt" else ["sh","gradlew"]
    subprocess.run([*wrapper,"--console=plain",":app:assembleDebug"],cwd=desktop,check=True)
    launcher=app/"build/outputs/apk/debug/app-debug.apk"
    verify_pair(launcher,fixture/"scenario.apk")
    RESULT.mkdir(parents=True,exist_ok=True)
    shutil.copy2(fixture/"scenario.apk",RESULT)
    shutil.copy2(launcher,RESULT/"desktop-qa.apk")
    print(f"UI testing only: {RESULT}")
