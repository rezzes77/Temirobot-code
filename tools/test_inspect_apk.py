"""Host checks for the Android Build Tools output reader. No SDK, keys or APK required."""
from dataclasses import replace
from io import BytesIO

from check_project import MENU, require
from inspect_apk import Definition, PREFIX, BASE, definitions, menu


def valid():
    base=PREFIX+"RobotMode;"
    rows=[Definition(base,(),BASE+"LinearOpMode;")]
    for name,(kind,group,impl) in MENU.items():
        rows.append(Definition(PREFIX+impl+";",((kind,name,group),),base,True,True))
    rows.append(Definition(PREFIX+"PortCheck;",(("Disabled","",""),
                ("TeleOp","Temirobot PortCheck","Diagnostics")),base,True,True))
    return rows


def sample():
    # Two classes have the same local number in different DEX files.
    # Other annotations in the dump can be attached to a field or a method.
    raw=f"""
Class #2 annotations:
Annotations on class
  VISIBILITY_RUNTIME {BASE}TeleOp; name="Temirobot Duo" group="Practice"
Annotations on method #0 'x'
  VISIBILITY_RUNTIME {BASE}Disabled;
Class #2            -
  Class descriptor  : '{PREFIX}PracticeDuo;'
  Access flags      : 0x0011 (PUBLIC FINAL)
  Superclass        : '{PREFIX}RobotMode;'
      name          : '<init>'
      type          : '(I)V'
      access        : 0x10001 (PUBLIC CONSTRUCTOR)
      name          : '<init>'
      type          : '()V'
      access        : 0x10001 (PUBLIC CONSTRUCTOR)
Class #3            -
  Class descriptor  : '{PREFIX}RobotMode;'
  Access flags      : 0x0401 (PUBLIC ABSTRACT)
  Superclass        : '{BASE}LinearOpMode;'
Class #2 annotations:
Annotations on class
  VISIBILITY_RUNTIME {BASE}TeleOp; group="Diagnostics" name="Temirobot PortCheck"
  VISIBILITY_RUNTIME {BASE}Disabled;
Class #2            -
  Class descriptor  : '{PREFIX}PortCheck;'
  Access flags      : 0x0011 (PUBLIC FINAL)
  Superclass        : '{PREFIX}RobotMode;'
      name          : '<init>'
      type          : '()V'
      access        : 0x10002 (PRIVATE CONSTRUCTOR)
      name          : 'doWork'
      type          : '()V'
      access        : 0x0001 (PUBLIC)
"""
    duo,parent,port=list(definitions(BytesIO(raw.encode())))
    require(duo.constructor and duo.public and duo.parent==parent.path,"public constructor")
    require(duo.annotations==(("TeleOp","Temirobot Duo","Practice"),),"method annotation leaked")
    require(not parent.annotations and not parent.public and parent.parent==BASE+"LinearOpMode;","parent")
    require(port.public and not port.constructor and ("Disabled","","") in port.annotations,"port")


def main():
    sample()
    original=valid()
    require(len(menu(original)["modes"])==17,"normal DEX menu")
    count=0

    def fails(rows):
        nonlocal count
        try:
            menu(rows)
        except ValueError:
            count+=1
            return
        raise AssertionError("invalid compiled registration accepted")

    for i,row in enumerate(original[1:-1],1):
        ((kind,name,group),)=row.annotations
        fails(original[:i]+original[i+1:])
        for patch in [dict(parent=BASE+"Gamepad;"),dict(parent=row.path),dict(public=False),
                      dict(constructor=False),dict(annotations=()),dict(path=PREFIX+"Other;"),
                      dict(annotations=(("Other",name,group),)),dict(annotations=((kind,name,"Other"),)),
                      dict(annotations=((kind,name+" ",group),)),dict(annotations=(("Disabled","",""),)+row.annotations),
                      dict(annotations=2*row.annotations)]:
            fails(original[:i]+[replace(row,**patch)]+original[i+1:])
    fails(original[:-1])
    fails(original[:-1]+[replace(original[-1],annotations=original[-1].annotations[1:])])
    fails(original[:-1]+[replace(original[-1],annotations=original[-1].annotations[:1])])
    fails(original[1:])
    fails(original+original[:1])
    fails(original+[replace(original[1],path=PREFIX+"DuplicateLabel;")])
    print("APK reader PASS 17 registrations, public constructors, method annotations, multidex, rejected",count)


if __name__=="__main__":
    main()
