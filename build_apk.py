"""Build the standalone RED Speedo APK using the SDK installed for RED Android builds."""
from pathlib import Path
import subprocess
import zipfile
import shutil

root = Path(__file__).resolve().parent
home = Path.home()
work = home / "athlon-android-build"
sdk = work / "sdk"
android = sdk / "android-34" / "android.jar"
tools = sdk / "android-15"
out = root / "out"
classes = out / "classes"
dex = out / "dex"
out.mkdir(exist_ok=True)
for directory in (classes, dex):
    if directory.exists():
        shutil.rmtree(directory)
classes.mkdir(exist_ok=True)
dex.mkdir(exist_ok=True)

def run(*args):
    subprocess.run([str(x) for x in args], check=True)

java_sources = sorted(root.glob("src/**/*.java"))
run("javac", "-encoding", "UTF-8", "-source", "17", "-target", "17",
    "-classpath", android, "-d", classes, *java_sources)
run(tools / "d8", "--lib", android, "--min-api", "31", "--output", dex,
    *classes.glob("**/*.class"))
run(tools / "aapt2", "compile", "--dir", root / "res", "-o", out / "resources.zip")
run(tools / "aapt2", "link", "-o", out / "unsigned.apk", "-I", android,
    "--manifest", root / "AndroidManifest.xml", out / "resources.zip")
with zipfile.ZipFile(out / "unsigned.apk", "a", zipfile.ZIP_DEFLATED) as apk:
    apk.write(dex / "classes.dex", "classes.dex")
run(tools / "zipalign", "-f", "4", out / "unsigned.apk", out / "aligned.apk")
keys = work / "signing"
run(tools / "apksigner", "sign", "--ks", keys / "bridge.p12",
    "--ks-pass", "file:" + str(keys / "password"), "--out", out / "RED-Garage.apk", out / "aligned.apk")
run(tools / "apksigner", "verify", "--verbose", out / "RED-Garage.apk")
print("APK:", out / "RED-Garage.apk")
