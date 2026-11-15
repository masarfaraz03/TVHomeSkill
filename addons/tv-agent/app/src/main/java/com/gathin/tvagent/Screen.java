package com.gathin.tvagent;

import android.accessibilityservice.AccessibilityService;
import android.graphics.Rect;
import android.view.accessibility.AccessibilityNodeInfo;

import java.util.ArrayList;
import java.util.List;

/**
 * The active window as numbered lines Claude can read, and the nodes behind the numbers so a tool call can act
 * on "[7]". Password fields are named but their text is never read.
 */
final class Screen {
    private static final int MAX_ITEMS = 160;
    private static final int MAX_CHARS = 7000;

    private final List<AccessibilityNodeInfo> items = new ArrayList<>();

    String describe(AccessibilityService service) {
        items.clear();
        AccessibilityNodeInfo root = service.getRootInActiveWindow();
        if (root == null) return "Screen: not readable (video players and Live TV hide their content).";
        StringBuilder out = new StringBuilder("Screen: app ").append(root.getPackageName()).append('\n');
        walk(root, out);
        if (items.isEmpty()) out.append("(nothing readable on screen)\n");
        return out.toString();
    }

    AccessibilityNodeInfo get(int id) {
        return id >= 0 && id < items.size() ? items.get(id) : null;
    }

    private void walk(AccessibilityNodeInfo node, StringBuilder out) {
        if (node == null || !node.isVisibleToUser() || items.size() >= MAX_ITEMS || out.length() >= MAX_CHARS) return;
        boolean acts = node.isClickable() || node.isCheckable() || node.isScrollable() || node.isEditable();
        String label = label(node);
        if (label.isEmpty() && acts) label = childText(node, 3);
        if (!label.isEmpty() || node.isEditable() || node.isScrollable()) {
            int id = items.size();
            items.add(node);
            out.append('[').append(id).append("] ").append(kind(node));
            if (!label.isEmpty()) out.append(" \"").append(label).append('"');
            if (node.isClickable()) out.append(" clickable");
            if (node.isFocused() || node.isAccessibilityFocused()) out.append(" FOCUSED");
            if (node.isSelected()) out.append(" selected");
            if (node.isCheckable()) out.append(node.isChecked() ? " checked" : " unchecked");
            if (node.isScrollable()) out.append(" scrollable");
            if (node.isEditable()) out.append(" text-field");
            Rect r = new Rect();
            node.getBoundsInScreen(r);
            out.append(" @").append(r.centerX()).append(',').append(r.centerY()).append('\n');
        }
        for (int i = 0; i < node.getChildCount(); i++) walk(node.getChild(i), out);
    }

    private static String label(AccessibilityNodeInfo n) {
        if (n.isPassword()) return "(password field)";
        CharSequence t = n.getText();
        if (t == null || t.length() == 0) t = n.getContentDescription();
        if ((t == null || t.length() == 0) && n.isEditable()) t = n.getHintText();
        return clean(t);
    }

    private static String childText(AccessibilityNodeInfo n, int depth) {
        if (n == null || depth < 0) return "";
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < n.getChildCount() && sb.length() < 80; i++) {
            AccessibilityNodeInfo c = n.getChild(i);
            if (c == null) continue;
            String s = c.isPassword() ? "" : clean(c.getText() != null ? c.getText() : c.getContentDescription());
            if (s.isEmpty()) s = childText(c, depth - 1);
            if (!s.isEmpty()) sb.append(sb.length() > 0 ? " / " : "").append(s);
        }
        return sb.length() > 80 ? sb.substring(0, 80) : sb.toString();
    }

    private static String kind(AccessibilityNodeInfo n) {
        CharSequence c = n.getClassName();
        if (c == null) return "view";
        String s = c.toString();
        return s.substring(s.lastIndexOf('.') + 1);
    }

    private static String clean(CharSequence t) {
        if (t == null) return "";
        String s = t.toString().replace('\n', ' ').replace('"', '\'').trim();
        return s.length() > 80 ? s.substring(0, 80) + "…" : s;
    }
}
