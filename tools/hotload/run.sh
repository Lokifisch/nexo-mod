#!/bin/sh
# Proves a live redefinition with added methods works on a stock JVM (needs JDK 25+).
set -e
cd "$(dirname "$0")"
M=../../src/main/java/dev/nexoclient/nexomod/hotload
J=${JAVA_HOME:-/usr/lib/jvm/java-27-openjdk}/bin
T=$(mktemp -d); trap 'rm -rf "$T"' EXIT
mkdir "$T/v1" "$T/mixed" "$T/private" "$T/init" "$T/src1" "$T/src2" "$T/src3" "$T/src4"
cat > "$T/src4/Target.java" <<'J4'
public class Target extends Base { int n; private int secret = 40; private static int count; private String shout(String s) { return s; }
  private static final Object CACHE = new StringBuilder("x"); public String tick() { return "" + CACHE; } }
J4
cat > "$T/src1/Target.java" <<'J1'
public class Target extends Base { int n; private int secret = 40; private static int count; private String shout(String s) { return s + secret + count; } public String tick() { return "vanilla"; } }
J1
cat > "$T/src2/Target.java" <<'J2'
import java.util.function.Supplier;
public class Target extends Base { int n; private int secret = 40; private static int count; private String shout(String s) { return s + secret + count; }
  private String peek() { secret += 2; count++; return shout("|"); }
  private int hits; private String last; private static long total; private java.util.List<String> seen = new java.util.ArrayList<>(); private String tag = "t";
  private String added() { hits++; total += 5; String before = last; last = "x"; seen.add(tag); before = before + seen.size(); return "," + hits + total + before; }
  public String tick() { Supplier<String> lambda = () -> hook("vanilla"); Supplier<String> ref = Target::tail; return lambda.get() + ref.get() + peek() + added(); }
  private String hook(String s) { n++; Supplier<Integer> count = () -> n; return s + "+hook" + count.get() + this.up(); }
  private static String tail() { return "+static"; } }
J2
cat > "$T/src3/Target.java" <<'J3'
public class Target extends Base { int n; private int secret = 40; private static int count; private String shout(String s) { return s + secret + count; }
  public String tick() { return hook(); } private String hook() { java.util.function.Function<String, String> f = this::shout; return f.apply(""); } }
J3
for s in src1 src2 src3 src4; do echo 'public class Base { protected String up() { return "+up"; } }' > "$T/$s/Base.java"; done
"$J/javac" -d "$T/v1" "$T/src1/Target.java" "$T/src1/Base.java"
"$J/javac" -d "$T/mixed" "$T/src2/Target.java" "$T/src2/Base.java"
"$J/javac" -d "$T/private" "$T/src3/Target.java" "$T/src3/Base.java"
"$J/javac" -cp "$T/v1" -d "$T/v1" $M/Hoist.java $M/HoistAccess.java $M/HoistFields.java $M/HoistInterfaces.java $M/HoistDispatch.java HoistCheck.java
printf 'Premain-Class: HoistCheck\nCan-Redefine-Classes: true\n' > "$T/m.txt"
"$J/jar" cfm "$T/agent.jar" "$T/m.txt" -C "$T/v1" HoistCheck.class
"$J/javac" -d "$T/init" "$T/src4/Target.java" "$T/src4/Base.java"
nest() { mkdir "$T/$1" "$T/$1.src"; echo "public class Target { static class In { private int x; } $2 }" > "$T/$1.src/Target.java"; "$J/javac" -d "$T/$1" "$T/$1.src/Target.java"; }
nest nest0 'public String tick() { return ""; }'
nest nestbad 'public String tick() { return a(); } private String a() { return "" + new In().x; }'
nest nestok 'public String tick() { return a(); } private String a() { return "ok"; }'
bridge() { mkdir "$T/$1" "$T/$1.src"; echo "public class Target { public String tick() { return a\$mixinextras\$bridge\$$2(); } private String a\$mixinextras\$bridge\$$2() { return \"\"; } }" > "$T/$1.src/Target.java"; "$J/javac" -d "$T/$1" "$T/$1.src/Target.java"; }
mkdir -p "$T/iface/live" "$T/iface/next" "$T/iface/a" "$T/iface/b"
echo 'public class Host { }' > "$T/iface/a/Host.java"
echo 'public class Host implements Greets { public String greet(int n) { return "hi" + n; } }' > "$T/iface/b/Host.java"
echo 'interface Greets { String greet(int n); }' > "$T/iface/b/Greets.java"
echo 'class Caller { static String use(Object o) { return o instanceof Greets g ? g.greet(7) : "no"; } }' > "$T/iface/b/Caller.java"
"$J/javac" -d "$T/iface/live" "$T/iface/a/Host.java"
"$J/javac" -d "$T/iface/next" "$T"/iface/b/*.java
bridge bridge1 1
bridge bridge2 2
"$J/java" -javaagent:"$T/agent.jar" -cp "$T/v1" HoistCheck "$T/v1" "$T/mixed" "$T/private" "$T/init" "$T/nest0" "$T/nestbad" "$T/nestok" "$T/bridge1" "$T/bridge2" "$T/iface"
# Attaching from a helper process, with no flag on the target JVM.
"$J/javac" -d "$T/v1" $M/HotAgent.java $M/HotInstrumentation.java AttachCheck.java
"$J/java" -cp "$T/v1" AttachCheck
