package com.fiftythree.challenges.host;

import com.lowagie.text.Document;
import com.lowagie.text.Element;
import com.lowagie.text.Font;
import com.lowagie.text.FontFactory;
import com.lowagie.text.PageSize;
import com.lowagie.text.Paragraph;
import com.lowagie.text.Phrase;
import com.lowagie.text.pdf.PdfPCell;
import com.lowagie.text.pdf.PdfPTable;
import com.lowagie.text.pdf.PdfWriter;
import java.awt.Color;
import java.io.ByteArrayOutputStream;
import java.util.List;

/**
 * The invoice as a formatted email and as a PDF, from one set of figures, so
 * the attachment and the email can never disagree.
 */
final class InvoiceDocument {

  /** One line on the invoice. */
  record Line(String description, String amount) {}

  /** Everything printed on the invoice, already formatted. */
  record Model(String title, String number, String date, String businessName, String abn, String address,
      String billedOrg, String billedName, String billedEmail, List<Line> lines,
      String subtotal, String gst, String total, String paidNote, String forLabel) {}

  private static final Color BRAND = new Color(234, 88, 12);
  private static final Color MUTED = new Color(100, 100, 110);
  private static final Color RULE = new Color(225, 225, 230);

  private InvoiceDocument() {}

  // ─────────────────────────────── HTML email ───────────────────────────────

  static String html(Model m) {
    StringBuilder rows = new StringBuilder();
    for (Line l : m.lines()) {
      rows.append("<tr><td style=\"padding:10px 0;border-bottom:1px solid #eee\">").append(esc(l.description()))
          .append("</td><td style=\"padding:10px 0;border-bottom:1px solid #eee;text-align:right;white-space:nowrap\">")
          .append(esc(l.amount())).append("</td></tr>");
    }
    StringBuilder totals = new StringBuilder();
    if (m.gst() != null) {
      totals.append(totalRow("Subtotal (excl. GST)", m.subtotal(), false))
          .append(totalRow("GST (10%)", m.gst(), false));
    }
    totals.append(totalRow(m.gst() != null ? "Total (incl. GST)" : "Total", m.total(), true));

    return "<!doctype html><html><body style=\"margin:0;background:#f4f4f6;font-family:Arial,Helvetica,sans-serif;color:#1f1f29\">"
        + "<table role=\"presentation\" width=\"100%\" cellpadding=\"0\" cellspacing=\"0\" style=\"background:#f4f4f6;padding:24px 0\"><tr><td align=\"center\">"
        + "<table role=\"presentation\" width=\"600\" cellpadding=\"0\" cellspacing=\"0\" style=\"max-width:600px;width:100%;background:#fff;border-radius:12px;overflow:hidden\">"
        + "<tr><td style=\"background:#ea580c;padding:20px 28px;color:#fff\">"
        + "<div style=\"font-size:20px;font-weight:bold\">" + esc(m.businessName()) + "</div>"
        + "<div style=\"font-size:13px;opacity:.9\">" + esc(m.title()) + " " + esc(m.number()) + "</div></td></tr>"
        + "<tr><td style=\"padding:24px 28px\">"
        + "<p style=\"margin:0 0 16px;font-size:15px\">Thank you for your payment. Your " + esc(m.title().toLowerCase())
        + " is below and attached as a PDF for your records.</p>"
        + "<table role=\"presentation\" width=\"100%\" style=\"font-size:13px;margin-bottom:16px\"><tr>"
        + "<td valign=\"top\" style=\"width:50%\"><div style=\"color:#666;text-transform:uppercase;font-size:11px;font-weight:bold\">Billed to</div>"
        + nonBlank(m.billedOrg()) + nonBlank(m.billedName()) + nonBlank(m.billedEmail()) + "</td>"
        + "<td valign=\"top\" style=\"width:50%;text-align:right\">"
        + "<div><b>Invoice:</b> " + esc(m.number()) + "</div>"
        + "<div><b>Date:</b> " + esc(m.date()) + "</div>"
        + "<div><span style=\"display:inline-block;margin-top:4px;padding:2px 10px;border-radius:999px;background:#dcfce7;color:#166534;font-weight:bold\">PAID</span></div>"
        + "</td></tr></table>"
        + "<table role=\"presentation\" width=\"100%\" style=\"font-size:14px;border-collapse:collapse\">"
        + "<tr><th align=\"left\" style=\"padding:8px 0;border-bottom:2px solid #1f1f29\">Description</th>"
        + "<th align=\"right\" style=\"padding:8px 0;border-bottom:2px solid #1f1f29\">Amount</th></tr>"
        + rows + totals + "</table>"
        + "<p style=\"margin:16px 0 0;font-size:13px;color:#666\">" + esc(m.paidNote()) + "</p>"
        + (blank(m.forLabel()) ? "" : "<p style=\"margin:4px 0 0;font-size:13px;color:#666\">For: " + esc(m.forLabel()) + "</p>")
        + "</td></tr>"
        + "<tr><td style=\"padding:16px 28px;background:#fafafa;font-size:12px;color:#666\">"
        + esc(m.businessName()) + (blank(m.abn()) ? "" : " · ABN " + esc(m.abn()))
        + (blank(m.address()) ? "" : "<br>" + esc(m.address()))
        + "</td></tr></table></td></tr></table></body></html>";
  }

  private static String totalRow(String label, String value, boolean strong) {
    String w = strong ? "font-weight:bold;font-size:16px;" : "color:#444;";
    return "<tr><td style=\"padding:6px 0;" + w + "text-align:right\">" + esc(label)
        + "</td><td style=\"padding:6px 0 6px 16px;" + w + "text-align:right;white-space:nowrap\">" + esc(value) + "</td></tr>";
  }

  private static String nonBlank(String v) {
    return blank(v) ? "" : "<div>" + esc(v) + "</div>";
  }

  // ─────────────────────────────────── PDF ───────────────────────────────────

  static byte[] pdf(Model m) {
    try (ByteArrayOutputStream out = new ByteArrayOutputStream()) {
      Document doc = new Document(PageSize.A4, 48, 48, 48, 48);
      PdfWriter.getInstance(doc, out);
      doc.addTitle(m.title() + " " + m.number());
      doc.open();

      Font h1 = FontFactory.getFont(FontFactory.HELVETICA_BOLD, 20, BRAND);
      Font h2 = FontFactory.getFont(FontFactory.HELVETICA_BOLD, 12, Color.BLACK);
      Font body = FontFactory.getFont(FontFactory.HELVETICA, 10, Color.BLACK);
      Font muted = FontFactory.getFont(FontFactory.HELVETICA, 9, MUTED);
      Font bold = FontFactory.getFont(FontFactory.HELVETICA_BOLD, 10, Color.BLACK);
      Font big = FontFactory.getFont(FontFactory.HELVETICA_BOLD, 12, Color.BLACK);

      PdfPTable head = new PdfPTable(new float[] {3, 2});
      head.setWidthPercentage(100);
      PdfPCell left = cell(Element.ALIGN_LEFT);
      left.addElement(new Paragraph(m.businessName(), h1));
      if (!blank(m.abn())) left.addElement(new Paragraph("ABN " + m.abn(), muted));
      if (!blank(m.address())) left.addElement(new Paragraph(m.address(), muted));
      head.addCell(left);
      PdfPCell right = cell(Element.ALIGN_RIGHT);
      Paragraph t = new Paragraph(m.title().toUpperCase(), h2);
      t.setAlignment(Element.ALIGN_RIGHT);
      right.addElement(t);
      for (String s : new String[] {"Invoice " + m.number(), "Date " + m.date(), "PAID"}) {
        Paragraph p = new Paragraph(s, s.equals("PAID") ? bold : body);
        p.setAlignment(Element.ALIGN_RIGHT);
        right.addElement(p);
      }
      head.addCell(right);
      doc.add(head);

      doc.add(spacer(18));
      doc.add(new Paragraph("BILLED TO", muted));
      for (String s : new String[] {m.billedOrg(), m.billedName(), m.billedEmail()}) {
        if (!blank(s)) doc.add(new Paragraph(s, body));
      }
      doc.add(spacer(18));

      PdfPTable lines = new PdfPTable(new float[] {4, 1.4f});
      lines.setWidthPercentage(100);
      lines.addCell(headerCell("Description", Element.ALIGN_LEFT, bold));
      lines.addCell(headerCell("Amount", Element.ALIGN_RIGHT, bold));
      for (Line l : m.lines()) {
        lines.addCell(lineCell(l.description(), Element.ALIGN_LEFT, body));
        lines.addCell(lineCell(l.amount(), Element.ALIGN_RIGHT, body));
      }
      if (m.gst() != null) {
        lines.addCell(totalCell("Subtotal (excl. GST)", body));
        lines.addCell(totalCell(m.subtotal(), body));
        lines.addCell(totalCell("GST (10%)", body));
        lines.addCell(totalCell(m.gst(), body));
      }
      lines.addCell(totalCell(m.gst() != null ? "Total (incl. GST)" : "Total", big));
      lines.addCell(totalCell(m.total(), big));
      doc.add(lines);

      doc.add(spacer(14));
      doc.add(new Paragraph(m.paidNote(), muted));
      if (!blank(m.forLabel())) doc.add(new Paragraph("For: " + m.forLabel(), muted));
      doc.add(spacer(24));
      doc.add(new Paragraph("Thank you. Please keep this invoice for your records.", muted));
      doc.close();
      return out.toByteArray();
    } catch (Exception e) {
      throw new IllegalStateException("Could not build invoice PDF", e);
    }
  }

  private static PdfPCell cell(int align) {
    PdfPCell c = new PdfPCell();
    c.setBorder(PdfPCell.NO_BORDER);
    c.setHorizontalAlignment(align);
    return c;
  }

  private static PdfPCell headerCell(String text, int align, Font f) {
    PdfPCell c = new PdfPCell(new Phrase(text, f));
    c.setBorder(PdfPCell.BOTTOM);
    c.setBorderWidthBottom(1.5f);
    c.setHorizontalAlignment(align);
    c.setPaddingBottom(6);
    return c;
  }

  private static PdfPCell lineCell(String text, int align, Font f) {
    PdfPCell c = new PdfPCell(new Phrase(text, f));
    c.setBorder(PdfPCell.BOTTOM);
    c.setBorderColor(RULE);
    c.setHorizontalAlignment(align);
    c.setPaddingTop(7);
    c.setPaddingBottom(7);
    return c;
  }

  private static PdfPCell totalCell(String text, Font f) {
    PdfPCell c = new PdfPCell(new Phrase(text, f));
    c.setBorder(PdfPCell.NO_BORDER);
    c.setHorizontalAlignment(Element.ALIGN_RIGHT);
    c.setPaddingTop(5);
    return c;
  }

  private static Paragraph spacer(float h) {
    Paragraph p = new Paragraph(" ");
    p.setSpacingAfter(h - 10);
    return p;
  }

  private static boolean blank(String v) {
    return v == null || v.isBlank();
  }

  private static String esc(String v) {
    if (v == null) return "";
    return v.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;").replace("\"", "&quot;");
  }
}
