package com.fiftythree.challenges.viral;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * The content document of a viral challenge, cleaned to a fixed shape.
 *
 * Only known keys survive, every string is trimmed and length-capped, lists
 * are capped, and image/video fields keep only https URLs. Whatever an admin
 * types is stored and shown as text; nothing here is ever executed.
 */
public final class ViralContent {

  /** Image formats and their sizes (width x height), as the brief lists them. */
  public static final Map<String, int[]> FORMATS = Map.of(
      "hero", new int[] {1920, 1080},
      "card", new int[] {1200, 900},
      "instagram", new int[] {1080, 1350},
      "story", new int[] {1080, 1920},
      "share", new int[] {1200, 630});

  public static final Set<String> JUDGING_MODES = Set.of("public", "judges", "hybrid", "peoples_choice");

  private ViralContent() {}

  public static Map<String, Object> clean(Map<?, ?> in) {
    Map<?, ?> src = in == null ? Map.of() : in;
    Map<String, Object> out = new LinkedHashMap<>();
    out.put("hook", text(src.get("hook"), 200));
    out.put("label", text(src.get("label"), 80));
    out.put("series", "53-second-viral");
    out.put("parent_category", slug(src.get("parent_category"), "photography-film-digital"));
    out.put("description", text(src.get("description"), 2000));
    out.put("participants", text(src.get("participants"), 80));
    out.put("prep_time", text(src.get("prep_time"), 40));
    out.put("max_seconds", clampInt(src.get("max_seconds"), 5, 180, 53));
    out.put("entry_fee", clampDouble(src.get("entry_fee"), 0, 500, 0));
    out.put("region", text(src.get("region"), 80));
    out.put("involves_children", truthy(src.get("involves_children")));
    // Comments on entries showing children stay off whatever is sent.
    out.put("comments_disabled", truthy(src.get("comments_disabled")) || truthy(src.get("involves_children")));
    out.put("steps", steps(src.get("steps")));
    out.put("needs", strings(src.get("needs"), 12, 200));
    out.put("rules", strings(src.get("rules"), 20, 400));
    out.put("awards", strings(src.get("awards"), 8, 80));
    out.put("judging", strings(src.get("judging"), 8, 80));
    String mode = text(src.get("judging_mode"), 20);
    out.put("judging_mode", JUDGING_MODES.contains(mode) ? mode : "hybrid");
    out.put("image_prompts", formatMap(src.get("image_prompts"), false));
    out.put("images", formatMap(src.get("images"), true));
    out.put("image_alt", text(src.get("image_alt"), 300));
    out.put("example_video_url", url(src.get("example_video_url")));
    out.put("caption", text(src.get("caption"), 400));
    List<String> tags = new ArrayList<>();
    for (String t : strings(src.get("hashtags"), 12, 40)) {
      String h = t.replaceAll("[^A-Za-z0-9_#]", "");
      if (h.isEmpty()) continue;
      tags.add(h.startsWith("#") ? h : "#" + h);
    }
    out.put("hashtags", tags);
    return out;
  }

  /** What is still missing before a challenge may be published. */
  public static List<String> missingForPublish(Map<String, Object> c) {
    List<String> missing = new ArrayList<>();
    if (String.valueOf(c.get("hook")).isBlank()) missing.add("promotional hook");
    if (String.valueOf(c.get("description")).isBlank()) missing.add("description");
    if (!(c.get("steps") instanceof List<?> s) || s.isEmpty()) missing.add("how-to steps");
    Map<?, ?> images = c.get("images") instanceof Map<?, ?> m ? m : Map.of();
    for (String f : List.of("hero", "card", "share")) {
      if (String.valueOf(images.get(f) == null ? "" : images.get(f)).isBlank()) missing.add(f + " image");
    }
    if (String.valueOf(c.get("image_alt")).isBlank()) missing.add("image alt text");
    return missing;
  }

  private static List<Map<String, String>> steps(Object v) {
    List<Map<String, String>> out = new ArrayList<>();
    if (!(v instanceof List<?> list)) return out;
    for (Object o : list) {
      if (out.size() >= 6) break;
      if (!(o instanceof Map<?, ?> m)) continue;
      String t = text(m.get("text"), 300);
      if (t.isEmpty()) continue;
      Map<String, String> s = new LinkedHashMap<>();
      s.put("text", t);
      s.put("image_prompt", text(m.get("image_prompt"), 1500));
      s.put("image_url", url(m.get("image_url")));
      out.add(s);
    }
    return out;
  }

  private static Map<String, String> formatMap(Object v, boolean urls) {
    Map<?, ?> m = v instanceof Map<?, ?> mm ? mm : Map.of();
    Map<String, String> out = new LinkedHashMap<>();
    for (String f : List.of("hero", "card", "instagram", "story", "share")) {
      out.put(f, urls ? url(m.get(f)) : text(m.get(f), 1500));
    }
    return out;
  }

  static String text(Object v, int max) {
    if (v == null) return "";
    String s = String.valueOf(v).replace("\u0000", "").trim();
    return s.length() > max ? s.substring(0, max) : s;
  }

  static String url(Object v) {
    String s = text(v, 1000);
    return s.matches("(?i)https://[^\\s\"'<>]+") ? s : "";
  }

  private static String slug(Object v, String fallback) {
    String s = text(v, 60).toLowerCase().replace('_', '-');
    return s.matches("[a-z0-9-]+") ? s : fallback;
  }

  private static List<String> strings(Object v, int maxItems, int maxLen) {
    List<String> out = new ArrayList<>();
    if (!(v instanceof List<?> list)) return out;
    for (Object o : list) {
      if (out.size() >= maxItems) break;
      String s = text(o, maxLen);
      if (!s.isEmpty()) out.add(s);
    }
    return out;
  }

  static boolean truthy(Object v) {
    return v instanceof Boolean b ? b : "true".equalsIgnoreCase(String.valueOf(v)) || "1".equals(String.valueOf(v));
  }

  private static int clampInt(Object v, int lo, int hi, int d) {
    try {
      return Math.max(lo, Math.min(hi, (int) Math.round(Double.parseDouble(String.valueOf(v)))));
    } catch (NumberFormatException e) {
      return d;
    }
  }

  private static double clampDouble(Object v, double lo, double hi, double d) {
    try {
      double n = Double.parseDouble(String.valueOf(v));
      return Double.isFinite(n) ? Math.max(lo, Math.min(hi, n)) : d;
    } catch (NumberFormatException e) {
      return d;
    }
  }
}
