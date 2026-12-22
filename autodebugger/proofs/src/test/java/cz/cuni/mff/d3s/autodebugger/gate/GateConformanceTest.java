package cz.cuni.mff.d3s.autodebugger.gate;

import static cz.cuni.mff.d3s.autodebugger.gate.Decision.*;
import static cz.cuni.mff.d3s.autodebugger.gate.Decision.Answer.*;
import static cz.cuni.mff.d3s.autodebugger.gate.Decision.Compared.*;
import static org.junit.jupiter.api.Assertions.*;

import cz.cuni.mff.d3s.autodebugger.proofs.Model;
import java.nio.file.Path;
import java.util.*;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class GateConformanceTest {
  private record Case(String head, List<String> known, Report report) {
    String input() {
      var out =
          new StringBuilder(
              String.join(
                  " ",
                  head,
                  String.join(",", known),
                  report.base(),
                  report.to(),
                  report.notWeaker().name(),
                  Boolean.toString(report.weakeningApproved()),
                  report.teeth().name()));
      for (Row row : report.rows())
        out.append(';')
            .append(
                String.join(
                    " ",
                    row.call(),
                    row.compared().name(),
                    row.permitted().name(),
                    row.contracts().name(),
                    Boolean.toString(row.approved())));
      return out.toString();
    }

    String answer() {
      return decide(head, known, report)
          .map(s -> s.why().name() + s.call().map(c -> " " + c).orElse(""))
          .orElse("ACCEPT");
    }
  }

  @Test
  void firstObjectionMatchesBend(@TempDir Path directory) throws Exception {
    Model.require();
    Random random = new Random(20261222);
    List<Case> cases = new ArrayList<>();
    for (int i = 0; i < 6000; i++) cases.add(example(random, i % 2 == 1));
    var lines = cases.stream().map(Case::input).toList();
    var model = Model.run("gate", "gate", lines, directory);
    assertEquals(lines.size(), model.size());
    var reasons = EnumSet.noneOf(Reason.class);
    int accepted = 0;
    for (int i = 0; i < model.size(); i++) {
      String actual = cases.get(i).answer();
      assertEquals(model.get(i), actual, lines.get(i));
      if (actual.equals("ACCEPT")) accepted++;
      else reasons.add(Reason.valueOf(actual.split(" ", 2)[0]));
    }
    assertEquals(EnumSet.allOf(Reason.class), reasons);
    assertEquals(3000, accepted);
  }

  private static Case example(Random random, boolean spoil) {
    String base = Integer.toString(random.nextInt(8));
    List<Row> rows = new ArrayList<>();
    List<String> known = new ArrayList<>();
    int n = random.nextInt(8);
    for (int i = 0; i < n; i++) {
      String id = Integer.toString(i);
      if (random.nextBoolean()) known.add(id);
      boolean approved = random.nextBoolean();
      var compared =
          approved
              ? Compared.values()[random.nextInt(3)]
              : random.nextBoolean() ? EQUAL : DIFFERENT;
      var permitted = approved || compared == EQUAL ? Answer.values()[random.nextInt(3)] : YES;
      rows.add(
          new Row(
              id, compared, permitted, approved && random.nextBoolean() ? UNKNOWN : YES, approved));
    }
    String head = base;
    Answer teeth = YES;
    boolean approved = random.nextBoolean();
    Answer stronger = approved ? Answer.values()[random.nextInt(3)] : YES;
    if (spoil) {
      int first = random.nextInt(9);
      for (int k = 0; k < 3; k++) {
        int fault = k == 0 ? first : random.nextInt(9);
        String id = Integer.toString(10 + k);
        switch (fault) {
          case 0 -> head = "20";
          case 1 -> known.add(id);
          case 2 -> teeth = random.nextBoolean() ? UNKNOWN : NO;
          case 3, 4 -> {
            stronger = fault == 3 ? NO : UNKNOWN;
            approved = false;
          }
          case 5 -> rows.add(new Row(id, DIFFERENT, NO, NO, random.nextBoolean()));
          case 6 -> rows.add(new Row(id, EQUAL, YES, UNKNOWN, false));
          case 7 -> rows.add(new Row(id, NOT_COMPARABLE, YES, YES, false));
          default ->
              rows.add(new Row(id, DIFFERENT, random.nextBoolean() ? NO : UNKNOWN, YES, false));
        }
      }
    }
    Collections.shuffle(rows, random);
    return new Case(head, known, new Report(base, "42", stronger, approved, teeth, rows));
  }
}
