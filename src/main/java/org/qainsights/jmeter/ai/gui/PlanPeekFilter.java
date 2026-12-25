package org.qainsights.jmeter.ai.gui;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Set;

import javax.swing.tree.DefaultMutableTreeNode;
import javax.swing.tree.DefaultTreeModel;
import javax.swing.tree.TreePath;

import org.apache.jmeter.gui.tree.JMeterTreeNode;
import org.apache.jmeter.samplers.Sampler;
import org.qainsights.jmeter.ai.agent.jmeter.PlanChangeSet.PathEntry;

/**
 * Builds a row-hiding filtered {@link DefaultTreeModel} for Peek Plan search
 * and filter chips while preserving ancestor paths for matching descendants.
 * Works uniformly over both live {@link JMeterTreeNode} trees and pending-review
 * {@link PlanPeekChanges.PeekRow} overlay trees.
 */
final class PlanPeekFilter {

    private PlanPeekFilter() {
    }

    record Result(DefaultTreeModel model, List<TreePath> matchPaths) {
    }

    static final class FilteredRow extends DefaultMutableTreeNode {
        final Object source;
        final JMeterTreeNode live;
        final PlanPeekChanges.PeekRow peekRow;
        final boolean directMatch;

        private FilteredRow(
                Object source,
                JMeterTreeNode live,
                PlanPeekChanges.PeekRow peekRow,
                boolean directMatch) {
            super(source);
            this.source = source;
            this.live = live;
            this.peekRow = peekRow;
            this.directMatch = directMatch;
        }
    }

    static Result build(
            Object sourceRoot,
            JMeterTreeNode liveRoot,
            String query,
            String activeFilter,
            Set<JMeterTreeNode> warningNodes) {
        String normalizedQuery = query == null ? "" : query.trim().toLowerCase(Locale.ROOT);
        String filter = activeFilter == null ? "all" : activeFilter;
        Set<JMeterTreeNode> warnings = warningNodes == null ? Set.of() : warningNodes;

        FilteredRow root = wrap(sourceRoot, false);
        if (sourceRoot instanceof DefaultMutableTreeNode node) {
            for (int i = 0; i < node.getChildCount(); i++) {
                FilteredRow kept = filterSubtree(node.getChildAt(i), liveRoot, normalizedQuery, filter, warnings);
                if (kept != null) {
                    root.add(kept);
                }
            }
        }

        List<TreePath> matches = new ArrayList<>();
        collectDirectMatches(root, matches);
        return new Result(new DefaultTreeModel(root), List.copyOf(matches));
    }

    private static FilteredRow filterSubtree(
            Object candidate,
            JMeterTreeNode liveRoot,
            String normalizedQuery,
            String filter,
            Set<JMeterTreeNode> warnings) {
        boolean directMatch = matches(candidate, liveRoot, normalizedQuery, filter, warnings);
        List<FilteredRow> keptChildren = new ArrayList<>();
        if (candidate instanceof DefaultMutableTreeNode node) {
            for (int i = 0; i < node.getChildCount(); i++) {
                FilteredRow kept = filterSubtree(node.getChildAt(i), liveRoot, normalizedQuery, filter, warnings);
                if (kept != null) {
                    keptChildren.add(kept);
                }
            }
        }
        if (!directMatch && keptChildren.isEmpty()) {
            return null;
        }
        FilteredRow row = wrap(candidate, directMatch);
        for (FilteredRow child : keptChildren) {
            row.add(child);
        }
        return row;
    }

    private static FilteredRow wrap(Object source, boolean directMatch) {
        if (source instanceof PlanPeekChanges.PeekRow peekRow) {
            return new FilteredRow(source, peekRow.live, peekRow, directMatch);
        }
        if (source instanceof JMeterTreeNode live) {
            return new FilteredRow(source, live, null, directMatch);
        }
        return new FilteredRow(source, null, null, directMatch);
    }

    private static void collectDirectMatches(FilteredRow node, List<TreePath> matches) {
        if (node.directMatch) {
            matches.add(new TreePath(node.getPath()));
        }
        for (int i = 0; i < node.getChildCount(); i++) {
            collectDirectMatches((FilteredRow) node.getChildAt(i), matches);
        }
    }

    static boolean matches(
            Object treeNode,
            JMeterTreeNode liveRoot,
            String normalizedQuery,
            String activeFilter,
            Set<JMeterTreeNode> warnings) {
        JMeterTreeNode live = null;
        PlanPeekChanges.PeekRow row = null;
        if (treeNode instanceof PlanPeekChanges.PeekRow peekRow) {
            row = peekRow;
            live = peekRow.live;
        } else if (treeNode instanceof JMeterTreeNode jmeterNode) {
            live = jmeterNode;
        } else {
            return false;
        }
        boolean category = switch (activeFilter) {
            case "requests" -> isRequestNode(live, row);
            case "warnings" -> live != null && warnings.contains(live);
            case "changes" -> row != null && row.marker != null;
            default -> true;
        };
        if (!category) {
            return false;
        }
        if (normalizedQuery.isEmpty()) {
            return true;
        }
        if (live != null && PlanPeekDetails.searchableText(live, liveRoot)
                .toLowerCase(Locale.ROOT)
                .contains(normalizedQuery)) {
            return true;
        }
        if (row != null && row.change != null) {
            StringBuilder haystack = new StringBuilder();
            if (row.change.name() != null) {
                haystack.append(row.change.name()).append(' ');
            }
            if (row.change.className() != null) {
                haystack.append(row.change.className());
            }
            for (PathEntry entry : row.change.afterPath()) {
                haystack.append(' ').append(entry.name());
            }
            for (PathEntry entry : row.change.beforePath()) {
                haystack.append(' ').append(entry.name());
            }
            for (var property : row.change.properties()) {
                if (property.displayAfter() != null) {
                    haystack.append(' ').append(property.displayAfter());
                }
                if (property.displayBefore() != null) {
                    haystack.append(' ').append(property.displayBefore());
                }
            }
            return haystack.toString().toLowerCase(Locale.ROOT).contains(normalizedQuery);
        }
        return false;
    }

    private static boolean isRequestNode(JMeterTreeNode live, PlanPeekChanges.PeekRow row) {
        if (live != null) {
            return live.getTestElement() instanceof Sampler;
        }
        if (row == null || row.change == null) {
            return false;
        }
        String className = row.change.className();
        if (className == null || className.isBlank()) {
            return false;
        }
        if (className.indexOf('.') >= 0) {
            try {
                Class<?> resolved = Class.forName(className, false, PlanPeekFilter.class.getClassLoader());
                return Sampler.class.isAssignableFrom(resolved);
            } catch (Throwable ignored) {
                // Fall back to class-name heuristic when the class isn't on the classpath.
            }
        }
        String lower = className.toLowerCase(Locale.ROOT);
        return lower.contains("sampler") || lower.contains("http request") || lower.equals("httprequest");
    }
}
