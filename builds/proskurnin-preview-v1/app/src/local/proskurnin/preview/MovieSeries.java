package local.proskurnin.preview;

import java.util.*;
import org.json.*;

/** Only expand confirmed TMDB collections. Never infer membership from a shared word. */
final class MovieSeries {
    interface Catalog {
        JSONObject detail(int id) throws Exception;
        JSONObject collection(int id) throws Exception;
    }

    private static boolean usable(JSONObject item) {
        return item != null && item.optInt("id") > 0 && !item.optBoolean("adult")
                && item.optString("title").trim().length() > 0;
    }
    private static boolean exact(MovieQuery query, JSONObject item) {
        return query.matches(item.optString("title")) || query.matches(item.optString("original_title"));
    }
    private static boolean related(MovieQuery query, JSONObject item) {
        return query.related(item.optString("title")) || query.related(item.optString("original_title"));
    }
    private static int group(JSONObject item) {
        JSONObject group = item.optJSONObject("belongs_to_collection");
        return group == null ? 0 : group.optInt("id");
    }

    static List<JSONObject> find(MovieQuery q, JSONArray hits, Catalog catalog) throws Exception {
        Map<Integer,JSONObject> result = new LinkedHashMap<>();
        List<JSONObject> possible = new ArrayList<>();
        int collection = 0;
        boolean supported = false;
        for (int i=0; i<Math.min(20, hits.length()); i++) {
            JSONObject hit = hits.optJSONObject(i);
            if (!usable(hit) || !hit.optString("release_date").startsWith(q.year)) continue;
            if (!exact(q, hit)) {
                if (q.canExpand() && related(q, hit)) possible.add(hit);
                continue;
            }
            int id = hit.getInt("id");
            if (result.containsKey(id)) continue;
            JSONObject detail = catalog.detail(id);
            if (!usable(detail) || detail.optInt("id") != id || !exact(q,detail)
                    || !detail.optString("release_date").startsWith(q.year)) continue;
            result.put(id,detail);
            if (q.canExpand() && collection == 0 && group(detail)>0) {
                String name = detail.getJSONObject("belongs_to_collection").optString("name");
                // A film with its own subtitle should not pull in its entire franchise.
                if (!q.all && !name.isEmpty() && !q.collectionName(name)
                        && !new MovieQuery(detail.optString("title")).collectionName(name)
                        && !new MovieQuery(detail.optString("original_title")).collectionName(name)) continue;
                collection = group(detail);
                supported = detail.optBoolean("collection_lookup");
            }
        }
        if (!q.canExpand()) return new ArrayList<>(result.values());
        // Some series have subtitles even in the first film.
        if (result.isEmpty() && !possible.isEmpty()) {
            JSONObject detail = catalog.detail(possible.get(0).getInt("id"));
            JSONObject series = detail.optJSONObject("belongs_to_collection");
            if (usable(detail) && detail.optInt("id")==possible.get(0).optInt("id") && series != null && q.collectionName(series.optString("name"))) {
                result.put(detail.getInt("id"), detail);
                collection = group(detail);
                supported = detail.optBoolean("collection_lookup");
            }
        }
        if (collection <= 0) return new ArrayList<>(result.values());
        final int selected = collection;
        result.values().removeIf(item -> group(item) != selected);
        boolean loaded = false;
        if (supported) {
            try {
                JSONObject series = catalog.collection(collection);
                JSONArray parts = series.getJSONArray("parts");
                if (series.optInt("id") == collection) {
                    for (int i=0; i<parts.length() && result.size()<48; i++) {
                        JSONObject item = parts.optJSONObject(i);
                        if (!usable(item) || item.optString("release_date").length()<4) continue;
                        int id = item.getInt("id");
                        if (!result.containsKey(id)) result.put(id,item);
                    }
                    loaded = result.size()>1;
                }
            } catch (java.io.IOException | JSONException unavailable) { /* Older relay or temporary failure. */ }
        }
        if (!loaded) {
            // Existing relays expose only search and detail. Check each candidate's membership.
            for (JSONObject hit : possible) {
                int id = hit.getInt("id");
                if (result.containsKey(id)) continue;
                try {
                    JSONObject part = catalog.detail(id);
                    if (usable(part) && part.optInt("id")==id && group(part)==collection) result.put(id,part);
                } catch (java.io.IOException unavailable) { break; }
            }
        }
        List<JSONObject> ordered = new ArrayList<>(result.values());
        ordered.sort(Comparator.comparing(item -> item.optString("release_date","9999")));
        // Collection summaries omit runtime and genres. Fill the three main cards only.
        for (int i=0; i<Math.min(3,ordered.size()); i++) {
            JSONObject summary = ordered.get(i);
            if (summary.has("belongs_to_collection")) continue;
            int id = summary.getInt("id");
            try {
                JSONObject detail = catalog.detail(id);
                if (usable(detail) && detail.optInt("id")==id && group(detail)==collection)
                    ordered.set(i,detail);
            } catch (java.io.IOException unavailable) { break; }
        }
        return ordered;
    }
}
