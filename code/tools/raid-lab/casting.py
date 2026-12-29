"""Select repeatable encounters for the test server. This optional mod is never packaged."""
import json
import os
import subprocess as sp
from zipfile import ZipFile
from lab import HERE, JAVA, s


def choose(sd, selection):
    (sd / "lab-draw.txt").write_text(str(selection), encoding="ascii")


def install(sd, runtime, selection=0):
    fixture(sd,runtime,"casting","Cast")
    choose(sd, selection)


def fixture(sd,runtime,name,stem):
    folder = sd.parent / (name+"-classes")
    args = sd.parent / (name+".args")
    folder.mkdir()
    cp = runtime["server"] + os.pathsep + str(runtime["archive"])
    s.java_args(args, ["-proc:none", "-encoding", "UTF-8", "-cp", cp,
                       "-d", folder, HERE / (stem+"Fixture.java"), HERE / (name.title()+"Mixin.java")], "utf-8")
    sp.run([JAVA / "bin/javac.exe", "@" + str(args)], check=True, creationflags=sp.CREATE_NO_WINDOW)
    mods = sd / "mods"
    mods.mkdir(exist_ok=True)
    with ZipFile(mods / (name+"-lab.jar"), "w") as out:
        out.writestr("fabric.mod.json", json.dumps(dict(
            schemaVersion=1, id="raid_lab_"+name, version="1.0.0",
            environment="server", mixins=[name+".mixins.json"],
        )))
        out.writestr(name+".mixins.json", json.dumps(dict(
            required=True, package="smoke."+name, compatibilityLevel="JAVA_25",
            mixins=[name.title()+"Mixin"], injectors=dict(defaultRequire=1),
        )))
        for file in folder.rglob("*.class"):
            out.write(file, file.relative_to(folder).as_posix())
