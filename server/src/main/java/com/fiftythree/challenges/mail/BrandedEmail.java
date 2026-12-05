package com.fiftythree.challenges.mail;

import java.util.ArrayList;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Turns the plain-text emails the site writes into a branded HTML email (the
 * text is still sent alongside it for mail apps that show text only).
 *
 * <p>Every message keeps being written as readable text; the layout is read
 * from it, so no sender had to change:
 * <ul>
 *   <li>a code at the start ("368971 is your ... code") is shown large, in a box;
 *   <li>a line that is only a link becomes a button (its label is taken from
 *       the link: set a password, sign in, review, open);
 *   <li>indented "Label: value" lines become a details table;
 *   <li>"— The 53 Challenges team" becomes the sign-off;
 *   <li>other links in the text are clickable.
 * </ul>
 * Everything from the text is escaped, so nothing in a message can inject markup.
 */
public final class BrandedEmail {

  private static final String BLUE = "#2357D9";
  private static final String VIOLET = "#743DE0";
  private static final String PINK = "#FF4F81";
  private static final String INDIGO = "#172044";
  private static final String CLOUD = "#F4F6FD";
  private static final String MUTED = "#5B6478";

  private static final Pattern URL = Pattern.compile("https?://[^\\s<>\"]+");
  private static final Pattern ONLY_URL = Pattern.compile("^\\s*(https?://\\S+)\\s*$");
  private static final Pattern CODE_FIRST = Pattern.compile("^\\s*(\\d{4,8})\\s+is your (.+)$");
  private static final Pattern DETAIL = Pattern.compile("^\\s{2,}([^:]{1,40}):\\s+(.+)$");
  private static final Pattern SIGN_OFF = Pattern.compile("^\\s*[—–-]+\\s*(.+)$");

  private final String siteUrl;
  private final String logoUrl;

  public BrandedEmail(String siteUrl) {
    this.siteUrl = siteUrl == null || siteUrl.isBlank() ? "https://53challenges.com" : siteUrl.replaceAll("/+$", "");
    // The same emblem as the site header (Admin > Branding), kept on this
    // site so emails don't depend on where the branding upload is stored.
    this.logoUrl = this.siteUrl + "/brand/53-challenges-emblem.png";
  }

  /** The HTML version of a plain-text email. */
  public String render(String subject, String text) {
    String body = text == null ? "" : text.replace("\r\n", "\n");
    StringBuilder content = new StringBuilder();
    String signOff = null;

    List<String> blocks = new ArrayList<>(List.of(body.split("\n\\s*\n")));
    for (String block : blocks) {
      if (block.isBlank()) continue;
      List<String> lines = List.of(block.split("\n"));

      // A code at the very start: big and easy to copy.
      Matcher code = CODE_FIRST.matcher(lines.get(0));
      if (content.length() == 0 && code.matches()) {
        content.append(paragraph("Here is your code:"));
        content.append("<div style=\"margin:8px 0 24px;padding:18px 0;text-align:center;background:").append(CLOUD)
            .append(";border:1px dashed #C9D2F2;border-radius:14px;font:700 34px/1 'Segoe UI',Arial,sans-serif;"
                + "letter-spacing:10px;color:").append(INDIGO).append(";\">").append(esc(code.group(1))).append("</div>");
        continue;
      }
      // The sign-off ("— The 53 Challenges team").
      Matcher so = SIGN_OFF.matcher(block.trim());
      if (lines.size() == 1 && so.matches() && block.trim().length() < 60) {
        signOff = so.group(1);
        continue;
      }

      StringBuilder para = new StringBuilder();
      List<String[]> details = new ArrayList<>();
      for (String line : lines) {
        Matcher only = ONLY_URL.matcher(line);
        Matcher detail = DETAIL.matcher(line);
        if (only.matches()) {
          flush(content, para, details);
          content.append(button(only.group(1)));
        } else if (detail.matches()) {
          if (para.length() > 0) {
            content.append(paragraph(para.toString()));
            para.setLength(0);
          }
          details.add(new String[] {detail.group(1).trim(), detail.group(2).trim()});
        } else {
          if (!details.isEmpty()) {
            content.append(table(details));
            details.clear();
          }
          if (para.length() > 0) para.append('\n');
          para.append(line.trim());
        }
      }
      flush(content, para, details);
    }

    String title = esc(subject == null ? "" : subject);
    return "<!DOCTYPE html><html lang=\"en\"><head><meta charset=\"utf-8\">"
        + "<meta name=\"viewport\" content=\"width=device-width,initial-scale=1\">"
        + "<meta name=\"color-scheme\" content=\"light\"><title>" + title + "</title></head>"
        + "<body style=\"margin:0;padding:0;background:" + CLOUD + ";\">"
        + "<div style=\"display:none;max-height:0;overflow:hidden;\">" + title + "</div>"
        + "<table role=\"presentation\" width=\"100%\" cellpadding=\"0\" cellspacing=\"0\" style=\"background:" + CLOUD
        + ";padding:32px 12px;\"><tr><td align=\"center\">"
        + "<table role=\"presentation\" width=\"100%\" cellpadding=\"0\" cellspacing=\"0\" style=\"max-width:600px;\">"
        // Header band
        + "<tr><td style=\"background:" + INDIGO + ";background-image:linear-gradient(135deg," + BLUE + " 0%,"
        + VIOLET + " 60%," + PINK + " 100%);border-radius:20px 20px 0 0;padding:26px 32px;\">"
        + "<a href=\"" + esc(siteUrl) + "\" style=\"text-decoration:none;\">"
        + "<img src=\"" + esc(logoUrl) + "\" alt=\"53 Challenges\" width=\"81\" height=\"80\" style=\"display:block;width:81px;height:80px;"
        + "border:0;\"></a></td></tr>"
        // Card
        + "<tr><td style=\"background:#ffffff;border-radius:0 0 20px 20px;padding:34px 32px 30px;"
        + "box-shadow:0 10px 30px rgba(23,32,68,0.08);font:16px/1.6 'Segoe UI',Arial,sans-serif;color:" + INDIGO + ";\">"
        + "<h1 style=\"margin:0 0 18px;font:800 24px/1.3 'Segoe UI',Arial,sans-serif;color:" + INDIGO + ";\">" + title + "</h1>"
        + content
        + (signOff == null ? "" : "<p style=\"margin:26px 0 0;color:" + MUTED + ";\">Warm regards,<br>"
            + "<strong style=\"color:" + INDIGO + ";\">" + esc(signOff) + "</strong></p>")
        + "</td></tr>"
        // Footer
        + "<tr><td style=\"padding:22px 12px 0;text-align:center;font:12px/1.6 'Segoe UI',Arial,sans-serif;color:"
        + MUTED + ";\">53 Challenges · Ready. Set. Play!<br>"
        + "<a href=\"" + esc(siteUrl) + "\" style=\"color:" + BLUE + ";text-decoration:none;\">53challenges.com</a>"
        + " · <a href=\"" + esc(siteUrl) + "/privacy\" style=\"color:" + BLUE + ";text-decoration:none;\">Privacy</a>"
        + "<br>This email was sent by 53 Challenges about your activity on the site.</td></tr>"
        + "</table></td></tr></table></body></html>";
  }

  private void flush(StringBuilder content, StringBuilder para, List<String[]> details) {
    if (para.length() > 0) {
      content.append(paragraph(para.toString()));
      para.setLength(0);
    }
    if (!details.isEmpty()) {
      content.append(table(details));
      details.clear();
    }
  }

  private static String paragraph(String text) {
    return "<p style=\"margin:0 0 16px;\">" + linkify(esc(text)).replace("\n", "<br>") + "</p>";
  }

  private static String table(List<String[]> rows) {
    StringBuilder t = new StringBuilder("<table role=\"presentation\" width=\"100%\" cellpadding=\"0\" cellspacing=\"0\" "
        + "style=\"margin:4px 0 20px;background:" + CLOUD + ";border-radius:12px;\">");
    for (String[] r : rows) {
      t.append("<tr><td style=\"padding:10px 16px;width:38%;color:").append(MUTED)
          .append(";font-size:14px;vertical-align:top;\">").append(esc(r[0]))
          .append("</td><td style=\"padding:10px 16px;font-weight:600;font-size:14px;\">")
          .append(linkify(esc(r[1]))).append("</td></tr>");
    }
    return t.append("</table>").toString();
  }

  private static String button(String url) {
    String label = labelFor(url);
    return "<table role=\"presentation\" cellpadding=\"0\" cellspacing=\"0\" style=\"margin:6px 0 22px;\"><tr>"
        + "<td style=\"border-radius:999px;background:" + BLUE + ";\">"
        + "<a href=\"" + esc(url) + "\" style=\"display:inline-block;padding:14px 28px;font:700 16px 'Segoe UI',Arial,"
        + "sans-serif;color:#ffffff;text-decoration:none;border-radius:999px;\">" + esc(label) + " &rarr;</a></td></tr></table>"
        + "<p style=\"margin:-12px 0 20px;font-size:12px;color:" + MUTED + ";word-break:break-all;\">"
        + "Or paste this link into your browser: <a href=\"" + esc(url) + "\" style=\"color:" + BLUE + ";\">"
        + esc(url) + "</a></p>";
  }

  static String labelFor(String url) {
    String u = url.toLowerCase();
    if (u.contains("reset-password")) return "Set your password";
    if (u.contains("/login")) return "Sign in";
    if (u.contains("guardian")) return "Review and respond";
    if (u.contains("dashboard") || u.contains("/admin")) return "Open the dashboard";
    if (u.contains("/judge")) return "Open your judging workspace";
    if (u.contains("/vote") || u.contains("/entries")) return "View the entry";
    if (u.contains("/challenges/")) return "View the challenge";
    if (u.contains("invoice") || u.contains("pay")) return "View and pay";
    return "Open";
  }

  private static String linkify(String escaped) {
    Matcher m = URL.matcher(escaped);
    StringBuilder out = new StringBuilder();
    while (m.find()) {
      String url = m.group();
      String trail = "";
      while (url.endsWith(".") || url.endsWith(",") || url.endsWith(")")) {
        trail = url.charAt(url.length() - 1) + trail;
        url = url.substring(0, url.length() - 1);
      }
      m.appendReplacement(out, Matcher.quoteReplacement(
          "<a href=\"" + url + "\" style=\"color:" + BLUE + ";\">" + url + "</a>" + trail));
    }
    m.appendTail(out);
    return out.toString();
  }

  static String esc(String s) {
    if (s == null) return "";
    return s.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;").replace("\"", "&quot;").replace("'", "&#39;");
  }
}
