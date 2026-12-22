package com.hmoobgod.bfrevivedsync;

import java.io.IOException;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;

/** Checked projection of a current My Summoner profile, with no raw account identifier. */
final class R73BulkData {
    static final String SOURCE = "MY_SUMMONER_BULK_PROFILE";
    private static final String POSITIVE_ID = "[1-9][0-9]{0,31}";
    private static final String WHOLE = "0|[1-9][0-9]{0,15}";
    private static final Set<String> UNIT_NUM = names(
        "unit_id level max_level rarity cost bb_level sbb_level exp sphere_slots omni_boost elgif_id evolution_id " +
        "imp_hp imp_atk imp_def imp_rec sp_spent sp_available sp_max sp_selected_count");
    private static final Set<String> ITEM_NUM = names("owned stock worn type rarity");
    private static final Set<String> ACCOUNT_NUM = names(
        "level raid_rank raid_class exp exp_to_next deck_cost_cap active_squad hunter_rank " +
        "unit_box_used unit_box_capacity item_box_used item_box_capacity energy_now energy_max " +
        "arena_orbs_now arena_orbs_max gems zel karma merit_points merit_points_lifetime friend_points " +
        "hunter_orbs guild_tokens brave_medals brave_insignia brave_points_available brave_points_total");
    private static final Set<String> ACCOUNT_LIST = names("vortex_keys event_tokens summon_tickets selector_tickets");

    static final class Record {
        final String category;
        final String id;
        final Map<String,String> fields;

        Record(String category, String id, Map<String,String> fields) throws IOException {
            if (fields == null || fields.isEmpty() || fields.size() > 50) throw new IOException("bulk fields");
            boolean valid;
            switch (category) {
                case "UNITS": valid = R90Fast.id(id) && fields.containsKey("unit_id"); break;
                case "ITEMS":
                case "SPHERES":
                    String type = fields.get("type");
                    valid = R90Fast.id(id) && category.equals(isSphere(type) ? "SPHERES" : "ITEMS") &&
                        (fields.containsKey("owned") || fields.containsKey("stock") || fields.containsKey("worn"));
                    break;
                case "SQUADS":
                    valid = id.equals(fields.get("deck_type") + "-" + fields.get("number"));
                    break;
                case "ACCOUNT": valid = "current".equals(id); break;
                default: valid = false;
            }
            if (!valid) throw new IOException("bulk record");
            for (Map.Entry<String,String> field : fields.entrySet()) {
                if (!validField(category, field.getKey(), field.getValue())) throw new IOException("bulk field");
            }
            this.category = category;
            this.id = id;
            this.fields = Collections.unmodifiableMap(new TreeMap<>(fields));
        }
    }

    static boolean isSphere(String type) { return "3".equals(type) || "6".equals(type); }

    private static Set<String> names(String names) {
        return new HashSet<>(Arrays.asList(names.split(" ")));
    }

    static boolean validField(String category, String key, String value) {
        if (value == null || value.length() > 4500) return false;
        switch (category) {
            case "UNITS":
                if (key.equals("unit_id") || key.equals("elgif_id") || key.equals("dbb_partner_copy_id") || key.equals("evolution_id")) return R90Fast.id(value);
                if ("omni_boost".equals(key)) return value.length()==1&&value.charAt(0)>='0'&&value.charAt(0)<='3';
                if (UNIT_NUM.contains(key)) return R90Fast.whole(value);
                if (key.equals("locked") || key.equals("maxed") || key.equals("dual_bb") || key.equals("dbb_unlocked")) return bool(value);
                if (key.equals("sphere_by_slot")) return list(value, 8, POSITIVE_ID + "|empty");
                if (key.equals("spheres")) return list(value, 8, POSITIVE_ID);
                if (key.equals("sp_skill_ids")) return list(value, 128, POSITIVE_ID);
                return ("name".equals(key) || "type".equals(key) || "element".equals(key)) && PublicItemCatalog.label(value);
            case "ITEMS":
            case "SPHERES":
                if (ITEM_NUM.contains(key)) return R90Fast.whole(value);
                return ("name".equals(key) || "sphere_type".equals(key)) && PublicItemCatalog.label(value);
            case "SQUADS":
                if ("deck_type".equals(key) || "number".equals(key) || "cost".equals(key) || "cap".equals(key)) return R90Fast.whole(value);
                if (key.matches("slot_(?:[1-9]|10)_copy_id")) return R90Fast.id(value);
                if (key.matches("slot_(?:[1-9]|10)_leader")) return bool(value);
                return ("label".equals(key) || "kind".equals(key)) && PublicItemCatalog.label(value);
            case "ACCOUNT":
                if (ACCOUNT_NUM.contains(key)) return R90Fast.whole(value);
                return ACCOUNT_LIST.contains(key) && list(value, 64, POSITIVE_ID + ":(?:" + WHOLE + ")");
            default: return false;
        }
    }

    private static boolean list(String value, int max, String grammar) {
        String[] entries = value.split(",", -1);
        if (entries.length > max) return false;
        for (String entry : entries) if (!entry.matches(grammar)) return false;
        return true;
    }

    private static boolean bool(String value) { return "true".equals(value) || "false".equals(value); }
}
