#!/bin/bash
# usage: fetch_build.sh <Project> <bug> <workdir>   builds $W/<P>-<b>/{B,F}/{classes,tests}
set -u; P=$1; b=$2; W=$3/$P-$b; D=~/repos/defects4j/framework/projects/$P; J=$HOME/.jenv/versions/11.0.27/bin
case $P in Jsoup) U=jhy/jsoup;; *) U=apache/commons-$(echo $P | tr A-Z a-z);; esac
h=$(awk -F, -v b=$b '$1==b{print $3}' $D/active-bugs.csv); mkdir -p $W; cd $W
[ -d F/src ] || { curl -fsSL -m 45 https://codeload.github.com/$U/tar.gz/$h -o s.tgz && mkdir -p F && tar xzf s.tgz -C F --strip-components 1 && rm s.tgz && cp -R F B && (cd B && patch -s -p1 < $D/patches/$b.src.patch); } || { echo "$P-$b FETCH/PATCH FAILED"; exit 1; }
M=~/.m2/repository; CP=$(ls $M/junit/junit/4.12/*.jar | grep -v sources):$(find $M/org/hamcrest/hamcrest-core/1.3 -name '*.jar' | grep -v sources | head -1):$3/lib/commons-lang-2.6.jar
grep '^---' $D/trigger_tests/$b | sed 's/--- //' > triggers; cut -d: -f1 triggers | sort -u > tclasses
for v in B F; do ( cd $v; ms=src/main/java; [ -d $ms ] || ms=src/java; ts=src/test/java; [ -d $ts ] || ts=src/test; enc=UTF-8; case $P-$b in Lang-*|Codec-1) enc=ISO-8859-1;; esac; rm -rf classes tests; mkdir classes tests
 $J/javac -nowarn -g --release 8 -encoding $enc -cp $CP -d classes $(find $ms -name '*.java' ! -name package-info.java) > ../$v.main.log 2>&1 || { echo "$P-$b $v MAIN COMPILE FAILED: $(grep -m1 error: ../$v.main.log)"; exit; }
 [ -d src/main/resources ] && cp -R src/main/resources/. classes/; (cd $ms && find . -type f ! -name '*.java' | cpio -pdm --quiet ../../../$( [ $ms = src/java ] && echo classes_x || echo classes) 2>/dev/null)
 [ $ms = src/java ] && (cd src/java && find . -type f ! -name '*.java' -print0 | while IFS= read -r -d '' f; do mkdir -p ../../classes/$(dirname $f); cp $f ../../classes/$f; done)
 [ -d src/test/resources ] && cp -R src/test/resources/. tests/
 $J/javac -nowarn -g --release 8 -encoding $enc -cp classes:$CP -sourcepath $ts -d tests $(sed "s#\.#/#g; s#^#$ts/#; s#\$#.java#" ../tclasses) > ../$v.test.log 2>&1 || { echo "$P-$b $v TEST COMPILE FAILED: $(grep -m1 error: ../$v.test.log)"; exit; }
 perl -e 'alarm 60; exec @ARGV' $J/java -cp tests:classes:$CP org.junit.runner.JUnitCore $(cat ../tclasses) > ../$v.run.log 2>&1
 echo "$P-$b $v: $(grep -E '^(OK|Tests run)' ../$v.run.log) | $(grep -E '^[0-9]+\) ' ../$v.run.log | tr '\n' ' ' | cut -c1-200)" ) & done; wait
