# Results (2026-12-21, JDK 11.0.27, macOS arm64)

Rerun: `for b in "Lang 1" ...; do ./fetch_build.sh $b WORKDIR; done; ./stage1.sh WORKDIR; ./stage2.sh WORKDIR`
(needs commons-lang-2.6.jar in WORKDIR/lib, a Defects4J checkout, and jars in the local Gradle, Maven and DiSL folders).

## Stage 1: record and replay: 9 of 10 bugs pass, 27,042 of 27,061 calls replayed exactly
Codec-1 and Codec-2 supply 25,618 of those calls, so the per-bug lines matter more than the total.
```
Lang-1   calls=103 captured=103 faithful=103 exposing=1 (result differs 1) in-trigger=1 PASS
Lang-3   calls=96 captured=96 faithful=96 exposing=1 (result differs 1) in-trigger=1 PASS
Codec-1  calls=14016 captured=14016 faithful=14016 exposing=5 (result differs 5) in-trigger=5 PASS
Codec-2  calls=11602 captured=11602 faithful=11602 exposing=2 (result differs 0) in-trigger=2 PASS
Csv-1    calls=1046 captured=1046 faithful=1046 exposing=134 (result differs 0) in-trigger=1 PASS
Csv-2    calls=5 captured=5 faithful=5 exposing=1 (result differs 1) in-trigger=1 PASS
Cli-1    calls=5 captured=5 faithful=5 exposing=0 (result differs 0) in-trigger=0 FAIL
Cli-2    calls=1 captured=1 faithful=1 exposing=1 (result differs 0) in-trigger=1 PASS
Jsoup-1  calls=90 captured=90 faithful=90 exposing=4 (result differs 0) in-trigger=1 PASS
Jsoup-2  calls=97 captured=97 faithful=78 exposing=8 (result differs 0) in-trigger=1 PASS
```

## Stage 2: paired calls (two runs, identical output)
```
Lang-1   ours: 1 differences, reciprocal but TRIVIAL | random: 1.2 differences on average, reciprocal 16/20 (non-trivial 0)
      cause shown: input args[0] text: "0x80000000" in "0x80000000" vs "1234.5" in "1234.5"
      partners available: 102
Lang-3   ours: 1 differences, reciprocal but TRIVIAL | random: 2.8 differences on average, reciprocal 6/20 (non-trivial 3)
      cause shown: input args[0]: 3.40282354e+38 vs null
      partners available: 95
Codec-1  ours: 1 differences, reciprocal but TRIVIAL | random: 1.9 differences on average, reciprocal 2/20 (non-trivial 0)
      cause shown: locale: failing=tr, passing=en
      partners available: 13
Csv-2    ours: 3 differences, NO reciprocal pair | random: 3.5 differences on average, reciprocal 0/20 (non-trivial 0)
      partners available: 4
Cli-1    no pair possible
      partners available: 0  NO FAILING CALL
Cli-2    no pair possible
      partners available: 0
Jsoup-1  ours: 1 differences, reciprocal but TRIVIAL | random: 4.7 differences on average, reciprocal 12/20 (non-trivial 11)
      cause shown: input args[0]: org.jsoup.nodes.Document vs org.jsoup.nodes.Element
      partners available: 86
Csv-1    ours: 4 differences, RECIPROCAL (non-trivial) | random: 42.2 differences on average, reciprocal 0/20 (non-trivial 0)
      cause shown: input receiver.cb[1]: \r vs \n
      partners available: 912
Codec-2  ours: 1 differences, reciprocal but TRIVIAL | random: 8.9 differences on average, reciprocal 6/20 (non-trivial 5)
      cause shown: input receiver.modulus: 0 vs 1
      partners available: 11600
Jsoup-2  ours: 15 differences, NO reciprocal pair | random: 75.1 differences on average, reciprocal 0/20 (non-trivial 0)
      partners available: 70
```

## Reading
- Literal stop rule: 6 of 10 bugs give a reciprocal pair, so the idea is not dropped. Only ONE (Csv-1) is non-trivial, and
  non-trivial successes were declared in advance to be the ones that count. The pair idea alone is not supported.
- Csv-1 (carriage return vs newline) and Codec-1 (Turkish locale) name the real cause. The Lang-1, Lang-3 and Jsoup-1 pairs do not explain it.
- Limits: small, single-threaded libraries without network or database; the buggy method and the fixed version were known;
  recorded from process start, not by attaching; mutable static state is not captured (Jsoup-2 is a likely case, not confirmed).
