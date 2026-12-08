package etalii.adp.fbl.plugin;

import java.util.List;

import etalii.adp.fbl.family.json.JsonValue;

/**
 * What {@code read} is asked: the files to read.
 *
 * @param args the arguments the binding passes its plugin, or null
 * @param listing a folder subject's listing, with {@code body.listing} (FBL 0.26 §10.2): every folder under it with a
 *     trailing {@code /} and every file the file rules do not select, relative and {@code /}-separated, in ordinal order;
 *     empty otherwise
 */
public record PluginReadRequest(List<PluginFile> files, JsonValue args, List<String> listing) {

    public PluginReadRequest {
        files = List.copyOf(files);
        listing = List.copyOf(listing);
    }

    public PluginReadRequest(List<PluginFile> files, JsonValue args) {
        this(files, args, List.of());
    }
}
