package com.fiftythree.challenges.host;

import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import org.junit.jupiter.api.Test;

/** The invoice renders as a real PDF and as an email that carries the same figures. */
class InvoiceDocumentTest {

  private static InvoiceDocument.Model sample() {
    return new InvoiceDocument.Model("Tax invoice", "53C-9F2A11C0", "23 Nov 2026", "53 Challenges", "12 345 678 901",
        "1 Example St, Brisbane QLD 4000", "nsit delhi", "Raj Mehra", "raj@example.com",
        List.of(new InvoiceDocument.Line("Supported package — Six-Word Stories", "A$1,100.00"),
            new InvoiceDocument.Line("Legal & Compliance Review", "A$650.00")),
        "A$1,590.91", "A$159.09", "A$1,750.00", "Amount paid: A$1,750.00 by card, via Stripe.",
        "Host application — Six-Word Stories");
  }

  @Test
  void thePdfIsARealPdf() throws Exception {
    byte[] pdf = InvoiceDocument.pdf(sample());
    assertTrue(pdf.length > 1000);
    assertTrue(new String(pdf, 0, 5, StandardCharsets.ISO_8859_1).startsWith("%PDF-"));
    // A copy to look at, outside the build's own output.
    Path out = Path.of("target", "sample-invoice.pdf");
    Files.createDirectories(out.getParent());
    Files.write(out, pdf);
  }

  @Test
  void theEmailShowsTheSameFiguresAndEscapesText() {
    InvoiceDocument.Model m = new InvoiceDocument.Model("Tax invoice", "53C-1", "23 Nov 2026", "53 Challenges", "",
        "", "<b>Org</b>", "", "a@b.com", List.of(new InvoiceDocument.Line("Item", "A$10.00")),
        null, null, "A$10.00", "Paid", "");
    String html = InvoiceDocument.html(m);
    assertTrue(html.contains("A$10.00"));
    assertTrue(html.contains("&lt;b&gt;Org&lt;/b&gt;"), "applicant text is escaped, not rendered");
  }
}
