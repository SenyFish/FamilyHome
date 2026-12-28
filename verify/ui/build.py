"""Build a disposable offline UI exerciser. Only the verified APK is retained."""
from pathlib import Path
from tempfile import TemporaryDirectory
import os
import secrets
import subprocess
import zipfile

HERE = Path(__file__).resolve().parent
SDK = Path(os.environ["ANDROID_HOME"])
TOOLS = SDK / "build-tools/37.0.0"
PLATFORM = SDK / "platforms/android-37.0/android.jar"
os.chdir(HERE)

def run(*args, env=None):
    subprocess.run(list(map(str,args)),check=True,env=env)

with TemporaryDirectory(prefix="build-",dir=HERE) as temp:
    work=Path(temp)
    generated=work/"generated"
    classes=work/"classes"
    dex=work/"dex"
    for d in (generated,classes,dex):
        d.mkdir()
    run(TOOLS/"aapt2","compile","--dir","res","-o",work/"res.zip")
    run(TOOLS/"aapt2","link","-o",work/"base.apk","-I",PLATFORM,
        "--manifest","AndroidManifest.xml","--java",generated,work/"res.zip")
    files=sorted(Path("src").glob("*.java"))+sorted(generated.rglob("*.java"))
    run("javac","--release","17","-encoding","UTF-8","-proc:none","-Xlint:all",
        "-classpath",PLATFORM,"-d",classes,*files)
    run(TOOLS/"d8","--lib",PLATFORM,"--min-api","26","--output",dex,
        *sorted(classes.rglob("*.class")))
    with zipfile.ZipFile(work/"base.apk","a") as archive:
        archive.write(dex/"classes.dex","classes.dex",compress_type=zipfile.ZIP_DEFLATED)
    run(TOOLS/"zipalign","4",work/"base.apk",work/"aligned.apk")
    # Fresh per-build signing key. Neither password nor private key is persisted.
    signing_env={**os.environ,"SCENARIO_STORE":secrets.token_urlsafe(32)}
    key=work/"ephemeral.p12"
    run("keytool","-genkeypair","-alias","offline-qa","-dname","CN=Offline UI QA",
        "-keyalg","RSA","-keysize","2048","-validity","365","-keystore",key,
        "-storetype","PKCS12","-storepass:env","SCENARIO_STORE",env=signing_env)
    result=work/"scenario.apk"
    run(TOOLS/"apksigner","sign","--ks",key,"--ks-key-alias","offline-qa",
        "--ks-pass","env:SCENARIO_STORE","--out",result,work/"aligned.apk",env=signing_env)
    del signing_env
    run(TOOLS/"apksigner","verify","--verbose",result)
    run(TOOLS/"zipalign","-c","4",result)
    run(TOOLS/"aapt2","dump","permissions",result)
    run(TOOLS/"aapt2","dump","badging",result)
    with zipfile.ZipFile(result) as f:
        if f.testzip() is not None or "classes.dex" not in f.namelist():
            raise RuntimeError("APK archive verification failed")
    result.replace(HERE/"scenario.apk")
print("Verified",HERE/"scenario.apk")
