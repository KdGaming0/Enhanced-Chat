package com.github.kdgaming0.enhancedchat.chat;

import com.github.kdgaming0.enhancedchat.chat.render.ChatTextHelper;
import it.unimi.dsi.fastutil.objects.Reference2ObjectOpenHashMap;
import net.minecraft.client.multiplayer.chat.GuiMessage;
import net.minecraft.util.FormattedCharSequence;
import org.jspecify.annotations.Nullable;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Locale;

/**
 * Per-ChatComponent bookkeeping shared by every chat feature that needs to correlate a
 * displayed line with its source message.
 *
 * <p>The map is keyed on the {@link FormattedCharSequence} stored inside each
 * {@link GuiMessage.Line}, which is unique per displayed line. This gives O(1) lookups for:
 * <ul>
 *   <li>copy and delete resolution (content/line → parent message),</li>
 *   <li>selection outline rendering (parent identity comparison).</li>
 * </ul>
 *
 * <p>Line registration is bracketed by {@link #beginAddingLinesFor(GuiMessage)} and
 * {@link #finishAddingLines()} so callers don't have to pass the parent to every record call.
 */
public final class ChatLineTracker {

    private final Map<FormattedCharSequence, Entry> byContent = new Reference2ObjectOpenHashMap<>();
    private final Reference2ObjectOpenHashMap<GuiMessage, List<GuiMessage.Line>> linesByMessage = new Reference2ObjectOpenHashMap<>();
    private final Reference2ObjectOpenHashMap<GuiMessage, String> searchableText = new Reference2ObjectOpenHashMap<>();
    private final Reference2ObjectOpenHashMap<GuiMessage, String> tabText = new Reference2ObjectOpenHashMap<>();
    private long revision;
    private @Nullable GuiMessage pendingParent;
    private @Nullable GuiMessage selectedMessage;

    public void beginAddingLinesFor(GuiMessage parent) {
        this.pendingParent = parent;
    }

    public long getRevision() {
        return revision;
    }

    public void markHistoryChanged() {
        revision++;
    }

    public void forgetMessage(GuiMessage message) {
        searchableText.remove(message);
        tabText.remove(message);
        if (selectedMessage == message) selectedMessage = null;
        markHistoryChanged();
    }

    public void finishAddingLines() {
        this.pendingParent = null;
    }

    /**
     * Associates a freshly-added display line with its parent message, in both directions:
     * line&rarr;parent for hover/copy/delete resolution, and parent&rarr;lines so the compact
     * feature can drop a collapsed message's lines without a full rebuild.
     */
    public void recordLine(GuiMessage.Line line) {
        if (pendingParent == null) return;
        byContent.put(line.content(), new Entry(pendingParent));
        List<GuiMessage.Line> lines = linesByMessage.get(pendingParent);
        if (lines == null) {
            lines = new ArrayList<>(2);
            linesByMessage.put(pendingParent, lines);
        }
        lines.add(line);
    }

    public void evictLine(GuiMessage.Line line) {
        Entry entry = byContent.remove(line.content());
        if (entry == null) return;
        List<GuiMessage.Line> lines = linesByMessage.get(entry.parent);
        if (lines != null) {
            lines.remove(line);
            if (lines.isEmpty()) linesByMessage.remove(entry.parent);
        }
    }

    /**
     * Removes all display lines belonging to {@code message} from the tracker and returns them so
     * the caller can drop them from the live display queue. Used by the compact feature to discard
     * a collapsed duplicate in place, avoiding a full display-queue rebuild. Returns an empty list
     * when the message has no tracked lines (already trimmed or never displayed).
     */
    public List<GuiMessage.Line> takeLinesFor(GuiMessage message) {
        forgetMessage(message);
        List<GuiMessage.Line> lines = linesByMessage.remove(message);
        if (lines == null) return List.of();
        for (GuiMessage.Line line : lines) {
            byContent.remove(line.content());
        }
        return lines;
    }

    /**
     * Discards all per-line state AND any active selection. Use on full history clear.
     */
    public void clearAll() {
        clearLineMappings();
        selectedMessage = null;
    }

    /**
     * Discards per-line state only; leaves the selected message intact so the outline survives
     * display-queue rebuilds (e.g. rescale, tab switch) as long as the message still exists.
     */
    public void clearLineMappings() {
        pendingParent = null;
        markHistoryChanged();
        byContent.clear();
        linesByMessage.clear();
        searchableText.clear();
        tabText.clear();
    }

    public @Nullable GuiMessage parentFor(FormattedCharSequence content) {
        Entry entry = byContent.get(content);
        return entry == null ? null : entry.parent;
    }

    public @Nullable GuiMessage parentFor(GuiMessage.Line line) {
        return parentFor(line.content());
    }

    public @Nullable GuiMessage getSelectedMessage() {
        return selectedMessage;
    }

    public void setSelectedMessage(@Nullable GuiMessage message) {
        this.selectedMessage = message;
    }

    /**
     * Caches searchable text on demand until the message is evicted or the display is rebuilt.
     */
    public String getSearchableText(GuiMessage message) {
        String cached = searchableText.get(message);
        if (cached != null) return cached;
        String plain = getTabText(message).toLowerCase(Locale.ROOT);
        searchableText.put(message, plain);
        return plain;
    }

    /**
     * Caches plain text on demand, shared by tab and search filtering.
     */
    public String getTabText(GuiMessage message) {
        String cached = tabText.get(message);
        if (cached != null) return cached;
        String plain = ChatTextHelper.plainText(message.content());
        tabText.put(message, plain);
        return plain;
    }

    private record Entry(GuiMessage parent) {
    }
}
