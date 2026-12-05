package com.fiftythree.challenges.host;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.fiftythree.challenges.entity.CategoryEntity;
import com.fiftythree.challenges.entity.CategoryRepository;
import com.fiftythree.challenges.support.DocStore;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import org.springframework.http.ResponseEntity;
import org.springframework.stereotype.Service;

/**
 * Admin > Masters & packages on this site's own data (Phase 6 of removing
 * Base44): creative categories (table {@code category}), hosting packages
 * and add-on services (shown on the packages page and in the host wizard),
 * and ready-to-run idea templates. Also answers the public readers of them:
 * {@code hostPackages}, {@code hostServices} and the template library.
 *
 * <p>What a host is charged comes from {@link HostPricing}, never from these
 * records: a package's price here is display text. Add-on services are
 * seeded with the rate card's keys so the wizard's choices price correctly.
 */
@Service
public class MastersService {

  public static final Set<String> ACTIONS = Set.of("masters.get",
      "masters.categories.create", "masters.categories.update", "masters.categories.delete",
      "masters.packages.seedDefaults", "masters.packages.create", "masters.packages.update",
      "masters.packages.delete", "masters.services.create", "masters.services.update",
      "masters.services.delete", "masters.templates.create", "masters.templates.update",
      "masters.templates.delete", "masters.channels.create", "masters.channels.update",
      "masters.channels.delete", "masters.defaults.update");

  static final String PACKAGES = "host_package";
  static final String SERVICES = "host_service";
  static final String TEMPLATES = "idea_template";
  /** Social media accounts challenges are promoted on (Marketing tab tick boxes). */
  static final String CHANNELS = "social_channel";
  static final String CATEGORY_EXTRA = "category_extra";
  /** Standard prize budget a new challenge starts with (one document, id "budget"). */
  static final String DEFAULTS = "challenge_defaults";
  private static final String SEEDED = "masters_seeded";

  private final DocStore docs;
  private final CategoryRepository categories;

  public MastersService(DocStore docs, CategoryRepository categories) {
    this.docs = docs;
    this.categories = categories;
  }

  public boolean handles(String action) {
    return ACTIONS.contains(action);
  }

  @SuppressWarnings("unchecked")
  public ResponseEntity<?> handle(String action, Map<String, Object> p, String actor) {
    String id = str(p.get("id"));
    try {
      Object data = switch (action) {
        case "masters.get" -> {
          seedOnce(actor);
          Map<String, Object> out = new LinkedHashMap<>();
          out.put("categories", categoryRows(true));
          out.put("packages", sorted(docs.list(PACKAGES)));
          out.put("services", sorted(docs.list(SERVICES)));
          out.put("templates", sorted(docs.list(TEMPLATES)));
          out.put("channels", sorted(docs.list(CHANNELS)));
          out.put("defaults", challengeDefaults());
          yield out;
        }
        case "masters.defaults.update" -> Map.of("defaults", saveDefaults(map(p.get("defaults")), actor));
        case "masters.categories.create" -> saveCategory(null, map(p.get("category")), actor);
        case "masters.categories.update" -> saveCategory(id, map(p.get("category")), actor);
        case "masters.categories.delete" -> {
          categories.deleteById(id);
          docs.delete(CATEGORY_EXTRA, id);
          yield Map.of("deleted", true);
        }
        case "masters.packages.seedDefaults" -> Map.of("created", seedPackages(actor));
        case "masters.packages.create" -> save(PACKAGES, null,
            p.get("package") instanceof Map<?, ?> m ? (Map<String, Object>) m
                : Map.of("name", "New package", "is_active", false, "sort_order", 99), actor);
        case "masters.packages.update" -> save(PACKAGES, require(PACKAGES, id), map(p.get("package")), actor);
        case "masters.services.create" -> save(SERVICES, null,
            p.get("service") instanceof Map<?, ?> m ? (Map<String, Object>) m
                : Map.of("name", "New service", "is_active", false, "sort_order", 99), actor);
        case "masters.services.update" -> save(SERVICES, require(SERVICES, id), map(p.get("service")), actor);
        case "masters.templates.create" -> save(TEMPLATES, null, withDefault(map(p.get("template")),
            "status", "draft"), actor);
        case "masters.templates.update" -> save(TEMPLATES, require(TEMPLATES, id), map(p.get("template")), actor);
        case "masters.channels.create" -> save(CHANNELS, null,
            p.get("channel") instanceof Map<?, ?> m ? (Map<String, Object>) m
                : Map.of("name", "New account", "platform", "instagram", "is_active", true,
                    "sort_order", docs.list(CHANNELS).size() + 1), actor);
        case "masters.channels.update" -> save(CHANNELS, require(CHANNELS, id), map(p.get("channel")), actor);
        case "masters.packages.delete", "masters.services.delete", "masters.templates.delete",
            "masters.channels.delete" -> {
          String kind = action.contains("packages") ? PACKAGES : action.contains("services") ? SERVICES
              : action.contains("channels") ? CHANNELS : TEMPLATES;
          require(kind, id);
          docs.delete(kind, id);
          yield Map.of("deleted", true);
        }
        default -> throw new IllegalArgumentException("Unknown action " + action);
      };
      return ResponseEntity.ok(Map.of("ok", true, "data", data));
    } catch (IllegalArgumentException e) {
      return ResponseEntity.status(400).body(Map.of("ok", false,
          "error", Map.of("code", "invalid", "message", e.getMessage())));
    }
  }

  // ------------------------------------------------------------- public reads

  /** Active packages in display order. */
  public List<ObjectNode> activePackages() {
    seedOnce("system");
    return sorted(docs.list(PACKAGES)).stream().filter(MastersService::active).toList();
  }

  public List<ObjectNode> services(boolean includeInactive) {
    seedOnce("system");
    return sorted(docs.list(SERVICES)).stream().filter(s -> includeInactive || active(s)).toList();
  }

  public Optional<ObjectNode> service(String idOrKey) {
    return services(true).stream()
        .filter(s -> idOrKey.equals(s.path("id").asText()) || idOrKey.equals(s.path("key").asText()))
        .findFirst();
  }

  /** Templates with the given status ({@code null} for all), in curator order. */
  public List<ObjectNode> templates(String status) {
    return sorted(docs.list(TEMPLATES)).stream()
        .filter(t -> status == null || status.equals(t.path("status").asText("active")))
        .toList();
  }

  public Optional<ObjectNode> template(String id) {
    return docs.get(TEMPLATES, id);
  }

  // ------------------------------------------------------------- categories

  private List<Map<String, Object>> categoryRows(boolean includeInactive) {
    List<Map<String, Object>> out = new ArrayList<>();
    List<CategoryEntity> all = new ArrayList<>(categories.findAll());
    all.sort(Comparator.comparing((CategoryEntity c) -> c.getSortOrder() == null ? 0d : c.getSortOrder())
        .thenComparing(c -> c.getName() == null ? "" : c.getName()));
    for (CategoryEntity c : all) {
      if (!includeInactive && Boolean.FALSE.equals(c.getIsActive())) continue;
      out.add(categoryRow(c));
    }
    return out;
  }

  private Map<String, Object> categoryRow(CategoryEntity c) {
    Map<String, Object> row = new LinkedHashMap<>();
    row.put("id", c.getId());
    row.put("label", c.getName());
    row.put("name", c.getName());
    row.put("key", c.getSlug());
    row.put("description", c.getDescription());
    row.put("image_url", docs.get(CATEGORY_EXTRA, c.getId()).map(x -> x.path("image_url").asText("")).orElse(""));
    row.put("is_active", !Boolean.FALSE.equals(c.getIsActive()));
    row.put("sort_order", c.getSortOrder() == null ? 0 : c.getSortOrder());
    return row;
  }

  private Map<String, Object> saveCategory(String id, Map<String, Object> v, String actor) {
    CategoryEntity c;
    Instant now = Instant.now();
    if (id == null) {
      c = new CategoryEntity();
      c.setId(UUID.randomUUID().toString().replace("-", "").substring(0, 24));
      c.setCreatedDate(now);
      c.setStatus("active");
    } else {
      c = categories.findById(id).orElseThrow(() -> new IllegalArgumentException("This category no longer exists."));
    }
    String label = str(v.getOrDefault("label", c.getName()));
    if (label.isEmpty()) throw new IllegalArgumentException("A category needs a label.");
    c.setName(label);
    String key = str(v.get("key"));
    if (key.isEmpty() && c.getSlug() == null) key = slug(label);
    if (!key.isEmpty()) {
      String k = key;
      boolean taken = categories.findAll().stream()
          .anyMatch(o -> k.equals(o.getSlug()) && !o.getId().equals(c.getId()));
      if (taken) throw new IllegalArgumentException("Another category already uses the key " + key + ".");
      c.setSlug(key);
    }
    if (v.containsKey("description")) c.setDescription(str(v.get("description")));
    if (v.containsKey("is_active")) c.setIsActive(!Boolean.FALSE.equals(v.get("is_active")));
    if (v.get("sort_order") instanceof Number n) c.setSortOrder(n.doubleValue());
    c.setUpdatedDate(now);
    categories.save(c);
    if (v.containsKey("image_url")) {
      ObjectNode extra = docs.node();
      extra.put("id", c.getId());
      extra.put("image_url", str(v.get("image_url")));
      docs.save(CATEGORY_EXTRA, extra, actor);
    }
    return Map.of("category", categoryRow(c));
  }

  // ------------------------------------------------------------- defaults

  /** The standard prize budget: $100 to 1st place unless an admin changed it. */
  public Map<String, Object> challengeDefaults() {
    ObjectNode d = docs.get(DEFAULTS, "budget").orElse(null);
    Map<String, Object> out = new LinkedHashMap<>();
    out.put("prize_budget_cents", d == null ? 10000L : d.path("prize_budget_cents").asLong(10000));
    out.put("split_first", d == null ? 100 : d.path("split_first").asInt(100));
    out.put("split_second", d == null ? 0 : d.path("split_second").asInt(0));
    out.put("split_third", d == null ? 0 : d.path("split_third").asInt(0));
    out.put("funded_by", d == null ? "53 Challenges" : d.path("funded_by").asText("53 Challenges"));
    return out;
  }

  private Map<String, Object> saveDefaults(Map<String, Object> v, String actor) {
    long budget = num(v.get("prize_budget_cents"));
    if (budget < 0 || budget > 100_000_000L) throw new IllegalArgumentException("The prize budget must be between $0 and $1,000,000.");
    int a = (int) num(v.get("split_first"));
    int b = (int) num(v.get("split_second"));
    int c = (int) num(v.get("split_third"));
    if (a < 0 || b < 0 || c < 0 || a + b + c != 100) {
      throw new IllegalArgumentException("The 1st, 2nd and 3rd place shares must add up to 100%.");
    }
    String by = str(v.get("funded_by")).trim();
    ObjectNode d = docs.node();
    d.put("id", "budget");
    d.put("name", "Challenge budget");
    d.put("prize_budget_cents", budget);
    d.put("split_first", a);
    d.put("split_second", b);
    d.put("split_third", c);
    d.put("funded_by", by.isEmpty() ? "53 Challenges" : by.substring(0, Math.min(80, by.length())));
    docs.save(DEFAULTS, d, actor);
    return challengeDefaults();
  }

  private static long num(Object o) {
    if (o instanceof Number n) return Math.round(n.doubleValue());
    try { return Math.round(Double.parseDouble(String.valueOf(o).trim())); } catch (Exception e) { return -1; }
  }

  // ------------------------------------------------------------- documents

  private ObjectNode require(String kind, String id) {
    return docs.get(kind, id).orElseThrow(() -> new IllegalArgumentException("This item no longer exists."));
  }

  private Map<String, Object> save(String kind, ObjectNode existing, Map<String, Object> values, String actor) {
    ObjectNode doc = existing == null ? docs.node() : existing;
    values.forEach((k, v) -> {
      if (!"id".equals(k) && !"created_date".equals(k)) doc.set(k, docs.mapper().valueToTree(v));
    });
    String nameField = TEMPLATES.equals(kind) ? "template_name" : "name";
    if (doc.path(nameField).asText("").isBlank()) throw new IllegalArgumentException("A name is required.");
    if (SERVICES.equals(kind) && doc.path("key").asText("").isBlank()) {
      doc.put("key", slug(doc.path("name").asText()));
    }
    if (PACKAGES.equals(kind) && doc.path("key").asText("").isBlank()) {
      doc.put("key", slug(doc.path("name").asText()));
    }
    return Map.of("item", docs.save(kind, doc, actor));
  }

  /** Packages and add-on services from the rate card, the first time they are read. */
  private void seedOnce(String actor) {
    if (docs.get(SEEDED, "packages").isPresent()) return;
    if (docs.list(PACKAGES).isEmpty()) seedPackages(actor);
    if (docs.list(SERVICES).isEmpty()) seedServices(actor);
    ObjectNode marker = docs.node();
    marker.put("id", "packages");
    docs.save(SEEDED, marker, actor);
  }

  private int seedPackages(String actor) {
    Set<String> have = new java.util.HashSet<>();
    docs.list(PACKAGES).forEach(p -> have.add(p.path("key").asText()));
    int created = 0;
    Object[][] defaults = {
        {"self_service", "Self-service", "Run it yourself on 53 Challenges", "Free", "",
            List.of("Your challenge page", "Entries and public voting", "Results and winner badges"), false, 1},
        {"supported", "Supported", "We help you set it up and run it", "$149", "deposit",
            List.of("Everything in Self-service", "Set-up help from our team", "Moderation support"), true, 2},
        {"fully_managed", "Fully managed", "We run the whole challenge for you", "$299", "deposit",
            List.of("Everything in Supported", "Judging coordination", "Winner announcement and prizes"), false, 3},
    };
    for (Object[] d : defaults) {
      if (have.contains((String) d[0])) continue;
      ObjectNode p = docs.node();
      p.put("key", (String) d[0]);
      p.put("name", (String) d[1]);
      p.put("tagline", (String) d[2]);
      p.put("price", (String) d[3]);
      p.put("price_note", (String) d[4]);
      p.set("features", docs.mapper().valueToTree(d[5]));
      p.put("cta", "Get started");
      p.put("highlighted", (Boolean) d[6]);
      p.put("is_active", true);
      p.put("sort_order", (Integer) d[7]);
      docs.save(PACKAGES, p, actor);
      created++;
    }
    return created;
  }

  private void seedServices(String actor) {
    Object[][] defaults = {
        {"legal_review", "Legal review", 99, "legal", "compliance"},
        {"social_campaign", "Social campaign setup", 149, "marketing", "marketing"},
        {"entry_moderation", "Entry moderation", 99, "operations", "operations"},
        {"judging_panel", "Judging panel", 199, "operations", "operations"},
        {"prize_handling", "Prize handling", 79, "operations", "finance"},
        {"winner_showcase", "Winner showcase", 59, "creative", "design"},
    };
    int order = 1;
    for (Object[] d : defaults) {
      ObjectNode s = docs.node();
      s.put("key", (String) d[0]);
      s.put("name", (String) d[1]);
      s.put("price", (Integer) d[2]);
      s.put("category", (String) d[3]);
      s.put("queue", (String) d[4]);
      s.put("is_active", true);
      s.put("sort_order", order++);
      docs.save(SERVICES, s, actor);
    }
  }

  // ------------------------------------------------------------- helpers

  private static boolean active(JsonNode n) {
    return !(n.path("is_active").isBoolean() && !n.path("is_active").asBoolean());
  }

  private static List<ObjectNode> sorted(List<ObjectNode> list) {
    List<ObjectNode> out = new ArrayList<>(list);
    out.sort(Comparator.comparingDouble((ObjectNode n) -> n.path("sort_order").asDouble(0))
        .thenComparing(n -> n.path("created_date").asText("")));
    return out;
  }

  private static Map<String, Object> withDefault(Map<String, Object> m, String key, Object value) {
    Map<String, Object> out = new LinkedHashMap<>(m);
    out.putIfAbsent(key, value);
    return out;
  }

  @SuppressWarnings("unchecked")
  private static Map<String, Object> map(Object v) {
    return v instanceof Map<?, ?> m ? (Map<String, Object>) m : Map.of();
  }

  static String slug(String s) {
    return s.toLowerCase(Locale.ROOT).replaceAll("[^a-z0-9]+", "_").replaceAll("^_+|_+$", "");
  }

  private static String str(Object v) {
    return v == null ? "" : String.valueOf(v).trim();
  }
}
