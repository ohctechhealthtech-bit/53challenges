package com.fiftythree.challenges.misc;

import com.fasterxml.jackson.databind.JsonNode;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.springframework.stereotype.Service;

/**
 * Hosting packages for the pricing page and the host workspace, from Admin >
 * Masters & packages ({@link com.fiftythree.challenges.host.MastersService}).
 */
@Service
public class HostPackagesService {

  private final com.fiftythree.challenges.host.MastersService masters;

  public HostPackagesService(com.fiftythree.challenges.host.MastersService masters) {
    this.masters = masters;
  }

  /** Kept for callers that report "unavailable"; local packages are always available. */
  public static class PackagesUnavailableException extends RuntimeException {
    public PackagesUnavailableException(String message) {
      super(message);
    }
  }

  /** Active packages in display order, normalised for the pricing page. */
  public List<Map<String, Object>> activePackages() {
    List<Map<String, Object>> packages = new ArrayList<>();
    for (JsonNode p : masters.activePackages()) {
      List<String> benefits = new ArrayList<>();
      String intro = p.path("features_intro").asText("");
      if (!intro.isEmpty()) {
        benefits.add(intro);
      }
      for (JsonNode f : p.path("features")) {
        benefits.add(f.asText(""));
      }
      Map<String, Object> out = new LinkedHashMap<>();
      out.put("key", p.path("key").asText(""));
      out.put("name", p.path("name").asText(""));
      out.put("tagline", p.path("tagline").asText(""));
      out.put("price", p.path("price").asText(""));
      out.put("priceNote", p.path("price_note").asText(""));
      out.put("audience", p.path("audience").asText(""));
      out.put("benefits", benefits);
      out.put("cta", p.path("cta").asText(""));
      out.put("badge", p.path("badge").asText(""));
      out.put("highlight", p.path("highlighted").asBoolean(false));
      packages.add(out);
    }
    return packages;
  }

  public List<Map<String, Object>> activePackagesOrEmpty() {
    return activePackages();
  }
}
