"""Create an isolated launcher and a non-networked UI exercise app. Never installs either."""
from pathlib import Path
from tempfile import TemporaryDirectory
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
    RESULT.mkdir(parents=True,exist_ok=True)
    shutil.copy2(fixture/"scenario.apk",RESULT)
    shutil.copy2(app/"build/outputs/apk/debug/app-debug.apk",RESULT/"desktop-qa.apk")
    print(f"UI testing only: {RESULT}")
