package blusunrize.immersiveengineering.fabric;

import net.fabricmc.loader.api.FabricLoader;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import java.io.IOException;
import java.nio.file.*;
import java.util.*;
import java.util.regex.Pattern;

/** Immutable startup settings. Keep the section names and scalar types of the existing common TOML. */
final class IEConfig {
    private static final Logger LOG = LoggerFactory.getLogger(ImmersiveEngineering.MODID);
    record Wire(int length, int rate, double loss, int capacity, int io) {}
    final Map<String, Wire> wires;
    final double speed, dynamo, thermo;
    final int hammer, cutter, excavatorCost, excavatorYield;
    final boolean ores;

    static IEConfig load() {
        return load(FabricLoader.getInstance().getConfigDir().resolve("immersiveengineering-common.toml"));
    }

    static IEConfig load(Path file) {
        var input = new Settings();
        try {
            if (Files.notExists(file)) {
                var defaults = new IEConfig(input);
                Files.createDirectories(file.toAbsolutePath().getParent());
                try {
                    Files.writeString(file, input.template, StandardOpenOption.CREATE_NEW);
                    return defaults;
                } catch (FileAlreadyExistsException ignored) {
                    // Another instance just created it. Read its values below.
                }
            }
            input.read(Files.readAllLines(file));
        } catch (IOException e) {
            LOG.warn("Cannot access {}. Using defaults for this session.", file, e);
        }
        return new IEConfig(input);
    }

    private IEConfig(Settings s) {
        s.section("ores");
        s.template.append("# Generate IE ores in new overworld chunks. Restart to apply.\n");
        ores = s.flag("enabled", true);
        wires = Map.of("lv", wire(s, "copper", 16, 2048, .0125, 100000, 256),
                "mv", wire(s, "electrum", 16, 8192, .003, 1000000, 1024),
                "hv", wire(s, "hv", 32, 32768, .0008, 4000000, 4096));
        s.section("machines");
        dynamo = s.decimal("dynamo_output", 3, 0, 10000);
        thermo = s.decimal("thermoelectric_output", 1, 0, 10000);
        excavatorCost = s.integer("excavator_consumption", 4096, 1, 100000);
        s.template.append("# Set to -1 for unlimited yield.\n");
        excavatorYield = s.integer("excavator_yield", 38400, -1, Integer.MAX_VALUE);
        s.template.append("# Processing time multiplier. Does not change total energy required.\n");
        speed = s.decimal("time_multiplier", 1, 0.001, 100);
        s.section("tools");
        hammer = s.integer("hammer_durability", 100, 1, 65535);
        cutter = s.integer("cutter_durability", 250, 1, 65535);
    }

    private static Wire wire(Settings s, String name, int length, int rate, double loss, int capacity, int io) {
        s.section("wires." + name);
        return new Wire(s.integer("maxLength", length, 0, 128), s.integer("transferRate", rate, 0, 1000000),
                s.decimal("lossRatio", loss, 0, 1), s.integer("capacitorStorage", capacity, 1, 1000000000),
                s.integer("capacitorTransfer", io, 1, 1000000));
    }

    // Only the sectioned boolean and decimal number syntax used by the common file is needed.
    private static final class Settings {
        private static final Pattern NUMBER = Pattern.compile("[+-]?[0-9]++(?:\\.[0-9]++)?(?:[eE][+-]?[0-9]++)?");
        private static final Pattern SEPARATOR = Pattern.compile("(?<=[0-9])_(?=[0-9])");
        private final Map<String, String> values = new HashMap<>();
        private final StringBuilder template = new StringBuilder();
        private String section;

        void read(List<String> lines) {
            String prefix = "";
            for (String raw : lines) {
                int comment = raw.indexOf('#');
                String line = (comment < 0 ? raw : raw.substring(0, comment)).replace("\ufeff", "").strip();
                if (line.isEmpty()) continue;
                if (line.startsWith("[")) {
                    prefix = line.endsWith("]") ? line.substring(1, line.length()-1).strip() + "." : null;
                    continue;
                }
                int split = line.indexOf('=');
                if (split < 1 || prefix == null) continue;
                String key = prefix + line.substring(0, split).strip();
                values.put(key, line.substring(split+1).strip());
            }
        }

        void section(String name) {
            section = name;
            if (!template.isEmpty()) template.append('\n');
            template.append('[').append(name).append("]\n");
        }

        String value(String key, Object fallback) {
            template.append(key).append(" = ").append(fallback).append('\n');
            return values.getOrDefault(section + "." + key, fallback.toString());
        }

        boolean flag(String key, boolean fallback) {
            return switch (value(key, fallback)) {
                case "true" -> true;
                case "false" -> false;
                default -> invalid(key, fallback);
            };
        }

        int integer(String key, int fallback, int min, int max) {
            template.append("# Range: ").append(min).append(" ~ ").append(max).append('\n');
            String text = SEPARATOR.matcher(value(key, fallback)).replaceAll("");
            try {
                int v = Integer.parseInt(text);
                if (v >= min && v <= max) return v;
            } catch (NumberFormatException ignored) {}
            return invalid(key, fallback);
        }

        double decimal(String key, double fallback, double min, double max) {
            template.append("# Range: ").append(min).append(" ~ ").append(max).append('\n');
            String text = SEPARATOR.matcher(value(key, fallback)).replaceAll("");
            if (NUMBER.matcher(text).matches()) {
                double v = Double.parseDouble(text);
                if (v >= min && v <= max) return v;
            }
            return invalid(key, fallback);
        }

        private <T> T invalid(String key, T fallback) {
            LOG.warn("Invalid setting {}.{} in immersiveengineering-common.toml; using {}", section, key, fallback);
            return fallback;
        }
    }
}
