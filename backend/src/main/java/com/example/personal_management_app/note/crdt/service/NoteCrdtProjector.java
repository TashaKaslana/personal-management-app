package com.example.personal_management_app.note.crdt.service;

import com.example.personal_management_app.note.core.infrastructure.persistence.entities.Note;
import com.example.personal_management_app.note.core.infrastructure.persistence.entities.NoteTextStyle;
import com.example.personal_management_app.note.core.service.NoteSearchTextExtractor;
import lombok.RequiredArgsConstructor;
import org.automerge.AmValue;
import org.automerge.Document;
import org.automerge.ExpandMark;
import org.automerge.Mark;
import org.automerge.ObjectId;
import org.automerge.ObjectType;
import org.automerge.Read;
import org.automerge.Transaction;
import org.springframework.stereotype.Component;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;
import tools.jackson.databind.node.ArrayNode;
import tools.jackson.databind.node.ObjectNode;

import java.util.List;
import java.util.UUID;

/**
 * Bidirectional projector between JPA {@link Note} (JSONB {@code content}, {@code title}, styles,
 * {@code backgroundColor}, {@code searchText}) and the shared Automerge CRDT schema.
 * <p>
 * Schema keys match Android's {@code NoteCrdtSchema} exactly so both replicas exchange
 * compatible binary Automerge deltas.
 */
@Component
@RequiredArgsConstructor
public class NoteCrdtProjector {

    public static final int CURRENT_SCHEMA_VERSION = 1;
    public static final int CONTENT_DOCUMENT_VERSION = 2;

    // Root map keys
    public static final String KEY_SCHEMA_VERSION = "schemaVersion";
    public static final String KEY_TITLE = "title";
    public static final String KEY_TITLE_STYLE = "titleStyle";
    public static final String KEY_CONTENT_STYLE = "contentStyle";
    public static final String KEY_BACKGROUND_COLOR = "backgroundColor";
    public static final String KEY_BLOCKS = "blocks";

    // Style map keys
    public static final String KEY_FONT_SIZE = "fontSize";
    public static final String KEY_BOLD = "bold";
    public static final String KEY_ITALIC = "italic";
    public static final String KEY_UNDERLINE = "underline";

    // Block map keys
    public static final String KEY_ID = "id";
    public static final String KEY_TYPE = "type";
    public static final String KEY_TEXT = "text";
    public static final String KEY_HEADING = "heading";
    public static final String KEY_CHECKED = "checked";
    public static final String KEY_URI = "uri";
    public static final String KEY_DURATION_MS = "durationMs";
    public static final String KEY_PANEL_TYPE = "panelType";
    public static final String KEY_PANEL_NAME = "panelName";
    public static final String KEY_SHOW_BORDER = "showBorder";
    public static final String KEY_PINNED = "pinned";
    public static final String KEY_SHOW_PROGRESS = "showProgress";

    // Block type discriminators
    public static final String TYPE_TEXT = "Text";
    public static final String TYPE_CHECKBOX = "Checkbox";
    public static final String TYPE_IMAGE = "Image";
    public static final String TYPE_AUDIO = "Audio";
    public static final String TYPE_MODEL_BOX = "ModelBox";

    // Peritext mark names
    public static final String MARK_BOLD = "bold";
    public static final String MARK_ITALIC = "italic";
    public static final String MARK_UNDERLINE = "underline";

    public static final String DEFAULT_BACKGROUND_COLOR = "white";
    public static final String DEFAULT_HEADING = "Normal";
    public static final String DEFAULT_PANEL_TYPE = "Inherit";
    public static final String DEFAULT_PANEL_NAME = "Panel";

    private final JsonMapper jsonMapper;
    private final NoteSearchTextExtractor searchTextExtractor;

    /**
     * Lazily initializes a new Automerge {@link Document} from an existing {@link Note}'s
     * relational and JSONB fields when {@code note.crdtState} is null.
     */
    public Document bootstrapFromNote(Note note) {
        Document doc = new Document();
        try (Transaction tx = doc.startTransaction()) {
            tx.set(ObjectId.ROOT, KEY_SCHEMA_VERSION, CURRENT_SCHEMA_VERSION);

            JsonNode contentRoot = parseContentJson(note.getContent());
            JsonNode titleSpansNode = contentRoot != null ? contentRoot.get("titleSpans") : null;

            ObjectId titleObj = tx.set(ObjectId.ROOT, KEY_TITLE, ObjectType.TEXT);
            writeTextAndSpans(tx, titleObj, nonNull(note.getTitle()), titleSpansNode);

            ObjectId titleStyleObj = tx.set(ObjectId.ROOT, KEY_TITLE_STYLE, ObjectType.MAP);
            writeTextStyle(tx, titleStyleObj, note.getTitleStyle());

            ObjectId contentStyleObj = tx.set(ObjectId.ROOT, KEY_CONTENT_STYLE, ObjectType.MAP);
            writeTextStyle(tx, contentStyleObj, note.getContentStyle());

            String bg = note.getBackgroundColor();
            tx.set(ObjectId.ROOT, KEY_BACKGROUND_COLOR,
                    (bg != null && !bg.isBlank()) ? bg : DEFAULT_BACKGROUND_COLOR);

            ObjectId blocksListObj = tx.set(ObjectId.ROOT, KEY_BLOCKS, ObjectType.LIST);
            JsonNode blocksNode = contentRoot != null ? contentRoot.get("blocks") : null;
            if (blocksNode != null && blocksNode.isArray()) {
                writeBlocksFromJson(tx, blocksListObj, blocksNode);
            } else if (note.getContent() != null && !note.getContent().isBlank() && contentRoot == null) {
                // Legacy plain-text note fallback -> single Text block
                ObjectId blockObj = tx.insert(blocksListObj, 0L, ObjectType.MAP);
                tx.set(blockObj, KEY_ID, newBlockId());
                tx.set(blockObj, KEY_TYPE, TYPE_TEXT);
                ObjectId textObj = tx.set(blockObj, KEY_TEXT, ObjectType.TEXT);
                tx.spliceText(textObj, 0L, 0L, note.getContent());
                tx.set(blockObj, KEY_HEADING, DEFAULT_HEADING);
            }

            tx.commit();
        }
        return doc;
    }

    /**
     * Projects the current Automerge {@link Document} state back onto the JPA {@link Note}
     * entity's derived columns ({@code title}, {@code content} JSONB, {@code backgroundColor},
     * {@code titleStyle}, {@code contentStyle}, and {@code searchText}).
     */
    public void applyProjectionToNote(Document doc, Note note) {
        TextAndSpans titleAndSpans = readTextAndSpans(doc, ObjectId.ROOT, KEY_TITLE);
        String title = titleAndSpans.text();

        ObjectNode contentDoc = jsonMapper.createObjectNode();
        contentDoc.put("version", CONTENT_DOCUMENT_VERSION);
        contentDoc.set("titleSpans", titleAndSpans.spansArray());
        contentDoc.set("blocks", readBlocksToJson(doc, ObjectId.ROOT, KEY_BLOCKS));

        String contentJson = jsonMapper.writeValueAsString(contentDoc);

        note.setTitle(title);
        note.setContent(contentJson);
        note.setBackgroundColor(readString(doc, ObjectId.ROOT, KEY_BACKGROUND_COLOR, DEFAULT_BACKGROUND_COLOR));
        note.setTitleStyle(readTextStyle(doc, ObjectId.ROOT, KEY_TITLE_STYLE, note.getTitleStyle()));
        note.setContentStyle(readTextStyle(doc, ObjectId.ROOT, KEY_CONTENT_STYLE, note.getContentStyle()));
        note.setSearchText(searchTextExtractor.extract(title, contentJson));
    }

    private void writeTextStyle(Transaction tx, ObjectId styleObj, NoteTextStyle style) {
        NoteTextStyle effective = style != null ? style : new NoteTextStyle();
        tx.set(styleObj, KEY_FONT_SIZE, (double) effective.getFontSize());
        tx.set(styleObj, KEY_BOLD, effective.isBold());
        tx.set(styleObj, KEY_ITALIC, effective.isItalic());
        tx.set(styleObj, KEY_UNDERLINE, effective.isUnderline());
    }

    private void writeBlocksFromJson(Transaction tx, ObjectId blocksListObj, JsonNode blocksArray) {
        long index = 0;
        for (JsonNode entry : blocksArray) {
            if (entry == null || !entry.isObject()) {
                continue;
            }
            BlockJson parsed = unwrapBlockJson(entry);
            if (parsed == null) {
                continue;
            }
            ObjectId blockObj = tx.insert(blocksListObj, index++, ObjectType.MAP);
            writeBlockFromJson(tx, blockObj, parsed.type(), parsed.node());
        }
    }

    private void writeBlockFromJson(Transaction tx, ObjectId blockObj, String type, JsonNode node) {
        String id = stringField(node, "id");
        tx.set(blockObj, KEY_ID, (id != null && !id.isBlank()) ? id : newBlockId());
        tx.set(blockObj, KEY_TYPE, type);

        switch (type) {
            case TYPE_TEXT -> {
                ObjectId textObj = tx.set(blockObj, KEY_TEXT, ObjectType.TEXT);
                writeTextAndSpans(tx, textObj, nonNull(stringField(node, "text")), node.get("spans"));
                tx.set(blockObj, KEY_HEADING, nonBlankOrDefault(stringField(node, "heading"), DEFAULT_HEADING));
            }
            case TYPE_CHECKBOX -> {
                ObjectId textObj = tx.set(blockObj, KEY_TEXT, ObjectType.TEXT);
                writeTextAndSpans(tx, textObj, nonNull(stringField(node, "label")), node.get("spans"));
                tx.set(blockObj, KEY_HEADING, nonBlankOrDefault(stringField(node, "heading"), DEFAULT_HEADING));
                tx.set(blockObj, KEY_CHECKED, boolField(node, "checked", false));
            }
            case TYPE_IMAGE -> tx.set(blockObj, KEY_URI, nonNull(stringField(node, "uri")));
            case TYPE_AUDIO -> {
                tx.set(blockObj, KEY_URI, nonNull(stringField(node, "uri")));
                tx.set(blockObj, KEY_DURATION_MS, (double) longField(node, "durationMs", 0L));
                tx.set(blockObj, KEY_TITLE, nonNull(stringField(node, "title")));
            }
            case TYPE_MODEL_BOX -> {
                tx.set(blockObj, KEY_PANEL_NAME, nonBlankOrDefault(stringField(node, "name"), DEFAULT_PANEL_NAME));
                ObjectId textObj = tx.set(blockObj, KEY_TEXT, ObjectType.TEXT);
                writeTextAndSpans(tx, textObj, nonNull(stringField(node, "title")), node.get("titleSpans"));
                tx.set(blockObj, KEY_HEADING, nonBlankOrDefault(stringField(node, "titleHeading"), DEFAULT_HEADING));
                tx.set(blockObj, KEY_PANEL_TYPE, nonBlankOrDefault(stringField(node, "panelType"), DEFAULT_PANEL_TYPE));
                String bg = stringField(node, "backgroundColor");
                if (bg != null) {
                    tx.set(blockObj, KEY_BACKGROUND_COLOR, bg);
                } else {
                    tx.setNull(blockObj, KEY_BACKGROUND_COLOR);
                }
                tx.set(blockObj, KEY_SHOW_BORDER, boolField(node, "showBorder", true));
                tx.set(blockObj, KEY_PINNED, boolField(node, "pinned", false));
                tx.set(blockObj, KEY_SHOW_PROGRESS, boolField(node, "showProgress", false));
                ObjectId nestedListObj = tx.set(blockObj, KEY_BLOCKS, ObjectType.LIST);
                JsonNode nested = node.get("blocks");
                if (nested != null && nested.isArray()) {
                    writeBlocksFromJson(tx, nestedListObj, nested);
                }
            }
            default -> {
                // Unknown block type ignored safely
            }
        }
    }

    private void writeTextAndSpans(Transaction tx, ObjectId textObj, String text, JsonNode spansNode) {
        if (!text.isEmpty()) {
            tx.spliceText(textObj, 0L, 0L, text);
        }
        if (text.isEmpty() || spansNode == null || !spansNode.isArray()) {
            return;
        }
        int len = text.length();
        for (JsonNode span : spansNode) {
            if (span == null || !span.isObject()) {
                continue;
            }
            long start = Math.clamp(intField(span, "start", 0), 0, len);
            long end = Math.clamp(intField(span, "end", 0), 0, len);
            if (start >= end) {
                continue;
            }
            if (boolField(span, "bold", false)) {
                tx.mark(textObj, start, end, MARK_BOLD, true, ExpandMark.AFTER);
            }
            if (boolField(span, "italic", false)) {
                tx.mark(textObj, start, end, MARK_ITALIC, true, ExpandMark.AFTER);
            }
            if (boolField(span, "underline", false)) {
                tx.mark(textObj, start, end, MARK_UNDERLINE, true, ExpandMark.AFTER);
            }
        }
    }

    private ArrayNode readBlocksToJson(Read read, ObjectId parentObj, String key) {
        ArrayNode blocksArray = jsonMapper.createArrayNode();
        AmValue value = read.get(parentObj, key).orElse(null);
        if (!(value instanceof AmValue.List listVal)) {
            return blocksArray;
        }
        AmValue[] items = read.listItems(listVal.getId()).orElse(null);
        if (items == null) {
            return blocksArray;
        }
        for (AmValue item : items) {
            if (!(item instanceof AmValue.Map mapVal)) {
                continue;
            }
            ObjectNode blockNode = readBlockToJson(read, mapVal.getId());
            if (blockNode != null) {
                blocksArray.add(blockNode);
            }
        }
        return blocksArray;
    }

    private ObjectNode readBlockToJson(Read read, ObjectId blockObj) {
        String id = readString(read, blockObj, KEY_ID, null);
        String type = readString(read, blockObj, KEY_TYPE, null);
        if (id == null || type == null) {
            return null;
        }
        ObjectNode node = jsonMapper.createObjectNode();
        node.put("type", type);
        node.put("id", id);

        switch (type) {
            case TYPE_TEXT -> {
                TextAndSpans ts = readTextAndSpans(read, blockObj, KEY_TEXT);
                node.put("text", ts.text());
                node.put("heading", readString(read, blockObj, KEY_HEADING, DEFAULT_HEADING));
                node.set("spans", ts.spansArray());
            }
            case TYPE_CHECKBOX -> {
                TextAndSpans ts = readTextAndSpans(read, blockObj, KEY_TEXT);
                node.put("checked", readBoolean(read, blockObj, KEY_CHECKED, false));
                node.put("label", ts.text());
                node.put("heading", readString(read, blockObj, KEY_HEADING, DEFAULT_HEADING));
                node.set("spans", ts.spansArray());
            }
            case TYPE_IMAGE -> node.put("uri", readString(read, blockObj, KEY_URI, ""));
            case TYPE_AUDIO -> {
                node.put("uri", readString(read, blockObj, KEY_URI, ""));
                node.put("durationMs", readLong(read, blockObj, KEY_DURATION_MS, 0L));
                node.put("title", readString(read, blockObj, KEY_TITLE, ""));
            }
            case TYPE_MODEL_BOX -> {
                TextAndSpans ts = readTextAndSpans(read, blockObj, KEY_TEXT);
                node.put("name", nonBlankOrDefault(readString(read, blockObj, KEY_PANEL_NAME, DEFAULT_PANEL_NAME), DEFAULT_PANEL_NAME));
                node.put("title", ts.text());
                node.put("titleHeading", readString(read, blockObj, KEY_HEADING, DEFAULT_HEADING));
                node.set("titleSpans", ts.spansArray());
                node.put("panelType", readString(read, blockObj, KEY_PANEL_TYPE, DEFAULT_PANEL_TYPE));
                String bg = readNullableString(read, blockObj, KEY_BACKGROUND_COLOR);
                if (bg != null) {
                    node.put("backgroundColor", bg);
                } else {
                    node.putNull("backgroundColor");
                }
                node.put("showBorder", readBoolean(read, blockObj, KEY_SHOW_BORDER, true));
                node.put("pinned", readBoolean(read, blockObj, KEY_PINNED, false));
                node.put("showProgress", readBoolean(read, blockObj, KEY_SHOW_PROGRESS, false));
                node.set("blocks", readBlocksToJson(read, blockObj, KEY_BLOCKS));
            }
            default -> {
                return null;
            }
        }
        return node;
    }

    private NoteTextStyle readTextStyle(Read read, ObjectId parentObj, String key, NoteTextStyle existing) {
        NoteTextStyle target = existing != null ? existing : new NoteTextStyle();
        AmValue value = read.get(parentObj, key).orElse(null);
        if (!(value instanceof AmValue.Map mapVal)) {
            return target;
        }
        ObjectId objId = mapVal.getId();
        target.setFontSize((float) readDouble(read, objId, KEY_FONT_SIZE, NoteTextStyle.DEFAULT_FONT_SIZE));
        target.setBold(readBoolean(read, objId, KEY_BOLD, false));
        target.setItalic(readBoolean(read, objId, KEY_ITALIC, false));
        target.setUnderline(readBoolean(read, objId, KEY_UNDERLINE, false));
        return target;
    }

    private TextAndSpans readTextAndSpans(Read read, ObjectId parentObj, String key) {
        AmValue value = read.get(parentObj, key).orElse(null);
        if (value instanceof AmValue.Text textVal) {
            String text = read.text(textVal.getId()).orElse("");
            ArrayNode spans = marksToSpansArray(text.length(), read.marks(textVal.getId()));
            return new TextAndSpans(text, spans);
        }
        if (value instanceof AmValue.Str strVal) {
            return new TextAndSpans(strVal.getValue(), jsonMapper.createArrayNode());
        }
        return new TextAndSpans("", jsonMapper.createArrayNode());
    }

    private ArrayNode marksToSpansArray(int textLength, List<Mark> marks) {
        ArrayNode spans = jsonMapper.createArrayNode();
        if (textLength <= 0 || marks == null || marks.isEmpty()) {
            return spans;
        }

        boolean[] bold = new boolean[textLength];
        boolean[] italic = new boolean[textLength];
        boolean[] underline = new boolean[textLength];

        for (Mark mark : marks) {
            if (!(mark.getValue() instanceof AmValue.Bool boolVal) || !boolVal.getValue()) {
                continue;
            }
            int start = (int) Math.clamp(mark.getStart(), 0, textLength);
            int end = (int) Math.clamp(mark.getEnd(), 0, textLength);
            if (start >= end) {
                continue;
            }
            boolean[] target = switch (mark.getName()) {
                case MARK_BOLD -> bold;
                case MARK_ITALIC -> italic;
                case MARK_UNDERLINE -> underline;
                default -> null;
            };
            if (target == null) {
                continue;
            }
            for (int i = start; i < end; i++) {
                target[i] = true;
            }
        }

        int index = 0;
        while (index < textLength) {
            boolean b = bold[index];
            boolean it = italic[index];
            boolean u = underline[index];
            int end = index + 1;
            while (end < textLength && bold[end] == b && italic[end] == it && underline[end] == u) {
                end++;
            }
            if (b || it || u) {
                ObjectNode span = jsonMapper.createObjectNode();
                span.put("start", index);
                span.put("end", end);
                span.put("bold", b);
                span.put("italic", it);
                span.put("underline", u);
                spans.add(span);
            }
            index = end;
        }
        return spans;
    }

    private JsonNode parseContentJson(String content) {
        if (content == null || content.isBlank()) {
            return null;
        }
        try {
            JsonNode root = jsonMapper.readTree(content);
            if (root != null && root.isObject()) {
                return root;
            }
        } catch (JacksonException ignored) {
            // Plain text fallback
        }
        return null;
    }

    private BlockJson unwrapBlockJson(JsonNode entry) {
        String flatType = stringField(entry, "type");
        if (flatType != null && !flatType.isBlank()) {
            return new BlockJson(flatType, entry);
        }
        // Support legacy wrapped format {"Text": {...}}
        for (String candidate : List.of(TYPE_TEXT, TYPE_CHECKBOX, TYPE_IMAGE, TYPE_AUDIO, TYPE_MODEL_BOX)) {
            JsonNode inner = entry.get(candidate);
            if (inner != null && inner.isObject()) {
                return new BlockJson(candidate, inner);
            }
        }
        return null;
    }

    private String readString(Read read, ObjectId objId, String key, String fallback) {
        AmValue value = read.get(objId, key).orElse(null);
        return value instanceof AmValue.Str strVal ? strVal.getValue() : fallback;
    }

    private long readLong(Read read, ObjectId objId, String key, long fallback) {
        AmValue value = read.get(objId, key).orElse(null);
        if (value instanceof AmValue.F64 f64Val) {
            return (long) f64Val.getValue();
        }
        if (value instanceof AmValue.Int intVal) {
            return intVal.getValue();
        }
        if (value instanceof AmValue.UInt uIntVal) {
            return uIntVal.getValue();
        }
        return fallback;
    }

    private long longField(JsonNode node, String field, long fallback) {
        JsonNode value = node.get(field);
        return value != null && value.isNumber() ? value.asLong() : fallback;
    }

    private String readNullableString(Read read, ObjectId objId, String key) {
        AmValue value = read.get(objId, key).orElse(null);
        if (value instanceof AmValue.Str strVal) {
            return strVal.getValue();
        }
        return null;
    }

    private boolean readBoolean(Read read, ObjectId objId, String key, boolean fallback) {
        AmValue value = read.get(objId, key).orElse(null);
        return value instanceof AmValue.Bool boolVal ? boolVal.getValue() : fallback;
    }

    private double readDouble(Read read, ObjectId objId, String key, double fallback) {
        AmValue value = read.get(objId, key).orElse(null);
        if (value instanceof AmValue.F64 f64) {
            return f64.getValue();
        }
        if (value instanceof AmValue.Int i64) {
            return i64.getValue();
        }
        return fallback;
    }

    private String stringField(JsonNode node, String field) {
        JsonNode value = node.get(field);
        return value != null && value.isString() ? value.asString() : null;
    }

    private boolean boolField(JsonNode node, String field, boolean fallback) {
        JsonNode value = node.get(field);
        return value != null && value.isBoolean() ? value.asBoolean() : fallback;
    }

    private int intField(JsonNode node, String field, int fallback) {
        JsonNode value = node.get(field);
        return value != null && value.isNumber() ? value.asInt() : fallback;
    }

    private String nonNull(String value) {
        return value != null ? value : "";
    }

    private String nonBlankOrDefault(String value, String fallback) {
        return (value != null && !value.isBlank()) ? value : fallback;
    }

    private String newBlockId() {
        return UUID.randomUUID().toString().substring(0, 8);
    }

    private record TextAndSpans(String text, ArrayNode spansArray) {
    }

    private record BlockJson(String type, JsonNode node) {
    }
}
