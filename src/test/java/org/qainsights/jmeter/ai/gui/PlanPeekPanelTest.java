package org.qainsights.jmeter.ai.gui;

import java.awt.image.BufferedImage;
import java.awt.BorderLayout;
import java.awt.Color;
import java.awt.Component;
import java.awt.Container;
import java.awt.Dimension;
import java.awt.FontMetrics;
import java.awt.Rectangle;
import java.io.IOException;
import java.lang.reflect.InvocationTargetException;
import java.util.ArrayList;
import java.util.Enumeration;
import java.util.List;
import java.util.Set;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;
import java.nio.file.Files;
import java.nio.file.Path;

import javax.imageio.ImageIO;
import javax.swing.JFrame;
import javax.swing.JLabel;
import javax.swing.JPanel;
import javax.swing.JScrollPane;
import javax.swing.JTextArea;
import javax.swing.JTextField;
import javax.swing.JTextPane;
import javax.swing.JTree;
import javax.swing.JViewport;
import javax.swing.SwingUtilities;
import javax.swing.UIManager;
import javax.swing.plaf.basic.BasicHTML;
import javax.swing.plaf.basic.BasicTreeUI;
import javax.swing.tree.DefaultMutableTreeNode;
import javax.swing.tree.TreePath;
import javax.swing.text.StyleConstants;
import javax.swing.text.StyledDocument;

import com.github.weisj.darklaf.LafManager;
import com.github.weisj.darklaf.theme.DarculaTheme;
import com.github.weisj.darklaf.theme.IntelliJTheme;
import org.apache.jmeter.control.LoopController;
import org.apache.jmeter.control.WhileController;
import org.apache.jmeter.config.ConfigTestElement;
import org.apache.jmeter.config.CSVDataSet;
import org.apache.jmeter.gui.GuiPackage;
import org.apache.jmeter.gui.JMeterGUIComponent;
import org.apache.jmeter.gui.tree.JMeterTreeModel;
import org.apache.jmeter.gui.tree.JMeterTreeNode;
import org.apache.jmeter.protocol.http.config.gui.HttpDefaultsGui;
import org.apache.jmeter.protocol.http.sampler.HTTPSamplerBase;
import org.apache.jmeter.protocol.http.sampler.HTTPSamplerProxy;
import org.apache.jmeter.testelement.TestElement;
import org.apache.jmeter.testelement.TestPlan;
import org.apache.jmeter.threads.ThreadGroup;
import org.qainsights.jmeter.ai.agent.jmeter.PlanChangeSet;
import org.qainsights.jmeter.ai.agent.jmeter.PlanChangeSet.Group;
import org.qainsights.jmeter.ai.agent.jmeter.PlanChangeSet.Kind;
import org.qainsights.jmeter.ai.agent.jmeter.PlanChangeSet.NodeChange;
import org.qainsights.jmeter.ai.agent.jmeter.PlanPreview;
import org.qainsights.jmeter.ai.gui.theme.ThemeColors;
import org.qainsights.jmeter.ai.gui.theme.UiTokens;
import org.qainsights.jmeter.ai.gui.ds.DsButton;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.mockStatic;
import static org.mockito.Mockito.when;

class PlanPeekPanelTest {

    @Test
    void strikeLabelReservesTheWidthItPaintsDuringSearch() {
        var label = new PlanPeekPanel.StrikeLabel();
        java.awt.Font font = new java.awt.Font(java.awt.Font.SANS_SERIF, java.awt.Font.PLAIN, 14);
        label.setFont(font);
        String name = "Initialize eligibility: billing/fulfillment - 1";
        label.setText(name);
        int before = label.getPreferredSize().width;

        label.setHighlightQuery("eligibility");
        int during = label.getPreferredSize().width;

        assertEquals(before, during, "starting a search must not resize the name");
        assertTrue(during >= org.qainsights.jmeter.ai.gui.theme.TextRendering.width(name, font),
                "the name's full painted width fits, so its ending is not clipped");
    }

    @Test
    void rendersCompactScreenshotsWhenRequested() throws Exception {
        String screenshots = System.getProperty("peek.compact.screenshots");
        if (screenshots == null) {
            return;
        }
        Path directory = Files.createDirectories(Path.of(screenshots));
        var previousTheme = LafManager.getTheme();
        var previousLaf = UIManager.getLookAndFeel();
        Object prevPanelBg = UIManager.put("Panel.background", null);
        Object prevTextPaneBg = UIManager.put("TextPane.background", null);
        Object prevLabelFg = UIManager.put("Label.foreground", null);
        Object prevBorder = UIManager.put("Component.borderColor", null);
        try {
            for (int screenshot = 0; screenshot < 3; screenshot++) {
                int scenario = screenshot;
                boolean dark = screenshot != 1;
                boolean preview = screenshot == 2;
                String filename = switch (screenshot) {
                    case 0 -> "darcula-no-review.png";
                    case 1 -> "light-no-review.png";
                    default -> "darcula-pending-review.png";
                };
                SwingUtilities.invokeAndWait(() -> {
                    LafManager.install(dark ? new DarculaTheme() : new IntelliJTheme());
                    assertEquals(dark, ThemeColors.isDark());
                    PlanPeekChangesTest.Fixture fixture = PlanPeekChangesTest.fixture();
                    GuiPackage gui = mock(GuiPackage.class);
                    when(gui.getTreeModel()).thenReturn(fixture.model());
                    when(gui.getGui(any(TestElement.class))).thenReturn(mock(JMeterGUIComponent.class));
                    try (var singleton = mockStatic(GuiPackage.class)) {
                        singleton.when(GuiPackage::getInstance).thenReturn(gui);
                        JFrame frame = new JFrame();
                        frame.setDefaultCloseOperation(JFrame.DISPOSE_ON_CLOSE);
                        PlanPeekPanel panel = new PlanPeekPanel(() -> { }, () -> { }, () -> 440);
                        frame.add(panel, BorderLayout.CENTER);
                        try {
                            frame.setSize(430, 760);
                            frame.setVisible(true);
                            panel.open();
                            if (preview) {
                                panel.showChanges(fixture.preview());
                            }
                            JTree tree = findComponent(panel, JTree.class);
                            if (preview) {
                                PlanPeekChanges.PeekRow selected = rowNamed(tree.getModel().getRoot(), "Moved");
                                tree.setSelectionPath(new TreePath(selected.getPath()));
                            } else {
                                tree.setSelectionPath(new TreePath(fixture.a().getPath()));
                            }
                            frame.validate();
                            layoutDeep(panel);
                            if (scenario == 0) {
                                TreePath path = new TreePath(fixture.a().getPath());
                                int row = tree.getRowForPath(path);
                                Rectangle bounds = tree.getRowBounds(row);
                                Component rowRenderer = tree.getCellRenderer().getTreeCellRendererComponent(
                                        tree, fixture.a(), false, false, false, row, false);
                                rowRenderer.setSize(bounds.width, bounds.height);
                                layoutDeep(rowRenderer);
                                Container prefix = (Container) ((Container) rowRenderer).getComponent(0);
                                JLabel rowIcon = (JLabel) prefix.getComponent(2);
                                System.out.println("PEEK_COMPACT_ICON_X=" + (bounds.x + rowIcon.getX()));
                            }
                            BufferedImage image = new BufferedImage(
                                    panel.getWidth(), panel.getHeight(), BufferedImage.TYPE_INT_ARGB);
                            var graphics = image.createGraphics();
                            try {
                                panel.printAll(graphics);
                            } finally {
                                graphics.dispose();
                            }
                            ImageIO.write(image, "png",
                                    directory.resolve(filename).toFile());
                        } catch (IOException exception) {
                            throw new AssertionError(exception);
                        } finally {
                            frame.dispose();
                        }
                    }
                });
            }
            captureRichScreenshots(directory);
        } finally {
            SwingUtilities.invokeAndWait(() -> {
                LafManager.setTheme(previousTheme);
                try {
                    UIManager.setLookAndFeel(previousLaf);
                } catch (javax.swing.UnsupportedLookAndFeelException exception) {
                    throw new AssertionError(exception);
                }
                UIManager.put("Panel.background", prevPanelBg);
                UIManager.put("TextPane.background", prevTextPaneBg);
                UIManager.put("Label.foreground", prevLabelFg);
                UIManager.put("Component.borderColor", prevBorder);
            });
        }
    }

    private static void captureRichScreenshots(Path directory) throws Exception {
        for (int scenario = 0; scenario < 4; scenario++) {
            boolean dark = scenario != 1;
            boolean searchFiltered = scenario == 2;
            boolean zoomed = scenario == 3;
            String filename = switch (scenario) {
                case 0 -> "darcula-rich-inspector.png";
                case 1 -> "light-rich-inspector.png";
                case 2 -> "darcula-search-filtered.png";
                default -> "darcula-zoomed.png";
            };
            SwingUtilities.invokeAndWait(() -> {
                LafManager.install(dark ? new DarculaTheme() : new IntelliJTheme());
                JMeterTreeModel model = new JMeterTreeModel(new TestPlan("Checkout Plan"));
                JMeterTreeNode root = (JMeterTreeNode) model.getRoot();
                JMeterTreeNode plan = (JMeterTreeNode) root.getChildAt(0);
                ThreadGroup tg = new ThreadGroup();
                tg.setName("Checkout Flow");
                tg.setNumThreads(50);
                tg.setRampUp(60);
                LoopController loop = new LoopController();
                loop.setLoops(-1);
                tg.setSamplerController(loop);
                JMeterTreeNode group = new JMeterTreeNode(tg, model);
                model.insertNodeInto(group, plan, plan.getChildCount());

                CSVDataSet csv = new CSVDataSet();
                csv.setName("Users CSV");
                csv.setProperty("filename", "data/users.csv");
                csv.setProperty("variableNames", "username,password,region");
                model.insertNodeInto(new JMeterTreeNode(csv, model), group, group.getChildCount());

                ConfigTestElement defaults = new ConfigTestElement();
                defaults.setName("HTTP Request Defaults");
                defaults.setProperty(TestElement.GUI_CLASS, HttpDefaultsGui.class.getName());
                defaults.setProperty(HTTPSamplerBase.PROTOCOL, "https");
                defaults.setProperty(HTTPSamplerBase.DOMAIN, "api.staging.shop.io");
                model.insertNodeInto(new JMeterTreeNode(defaults, model), group, group.getChildCount());

                org.apache.jmeter.protocol.http.control.HeaderManager headers =
                        new org.apache.jmeter.protocol.http.control.HeaderManager();
                headers.setName("Auth Headers");
                headers.add(new org.apache.jmeter.protocol.http.control.Header("Authorization", "Bearer secret-jwt"));
                headers.add(new org.apache.jmeter.protocol.http.control.Header("Content-Type", "application/json"));
                model.insertNodeInto(new JMeterTreeNode(headers, model), group, group.getChildCount());

                HTTPSamplerProxy login = new HTTPSamplerProxy();
                login.setName("POST Login");
                login.setMethod("POST");
                login.setPath("/api/v2/auth/login");
                login.setPostBodyRaw(true);
                org.apache.jmeter.config.Arguments args = new org.apache.jmeter.config.Arguments();
                args.addArgument(new org.apache.jmeter.protocol.http.util.HTTPArgument(
                        "", "{\"email\":\"${username}\",\"sku\":\"${sku}\"}"));
                login.setArguments(args);
                login.setProperty(HTTPSamplerBase.CONNECT_TIMEOUT, "3000");
                JMeterTreeNode loginNode = new JMeterTreeNode(login, model);
                model.insertNodeInto(loginNode, group, group.getChildCount());

                org.apache.jmeter.extractor.json.jsonpath.JSONPostProcessor extractor =
                        new org.apache.jmeter.extractor.json.jsonpath.JSONPostProcessor();
                extractor.setName("Extract Token");
                extractor.setRefNames("authToken");
                extractor.setJsonPathExpressions("$.data.token");
                model.insertNodeInto(new JMeterTreeNode(extractor, model), loginNode, loginNode.getChildCount());

                HTTPSamplerProxy health = new HTTPSamplerProxy();
                health.setName("GET Health");
                health.setMethod("GET");
                health.setPath("/healthz");
                model.insertNodeInto(new JMeterTreeNode(health, model), group, group.getChildCount());

                GuiPackage gui = mock(GuiPackage.class);
                when(gui.getTreeModel()).thenReturn(model);
                when(gui.getGui(any(TestElement.class))).thenReturn(mock(JMeterGUIComponent.class));
                try (var singleton = mockStatic(GuiPackage.class)) {
                    singleton.when(GuiPackage::getInstance).thenReturn(gui);
                    JFrame frame = new JFrame();
                    PlanPeekPanel panel = new PlanPeekPanel(() -> { }, () -> { }, () -> 440);
                    frame.add(panel, BorderLayout.CENTER);
                    try {
                        frame.setSize(zoomed ? 500 : 440, 820);
                        frame.setVisible(true);
                        panel.open();
                        if (zoomed) {
                            panel.applyFont(UIManager.getFont("Label.font").deriveFont(15f));
                        }
                        JTree tree = findComponent(panel, JTree.class);
                        if (searchFiltered) {
                            JTextField search = findComponent(panel, JTextField.class);
                            search.setText("login");
                        } else {
                            tree.setSelectionPath(new TreePath(loginNode.getPath()));
                        }
                        frame.validate();
                        layoutDeep(panel);
                        BufferedImage image = new BufferedImage(
                                panel.getWidth(), panel.getHeight(), BufferedImage.TYPE_INT_ARGB);
                        var graphics = image.createGraphics();
                        try {
                            panel.printAll(graphics);
                        } finally {
                            graphics.dispose();
                        }
                        ImageIO.write(image, "png", directory.resolve(filename).toFile());
                    } catch (IOException exception) {
                        throw new AssertionError(exception);
                    } finally {
                        frame.dispose();
                    }
                }
            });
        }
    }

    @Test
    void editButtonIsInHeaderAndActionsFitAtMinimumWidth() throws Exception {
        onEdt(() -> {
            PlanPeekChangesTest.Fixture fixture = PlanPeekChangesTest.fixture();
            PlanPeekPanel panel = new PlanPeekPanel(() -> { }, () -> { }, () -> 440);
            panel.setSize(200, 760);
            panel.showChanges(fixture.preview());
            layoutDeep(panel);

            DsButton edit = findButtonByText(panel, "Edit in IDE");
            Container actions = edit.getParent();
            Container header = actions.getParent();
            JLabel livePlan = findLabel(panel, "Live plan · includes unsaved edits");
            assertNotNull(livePlan);
            assertTrue(actions.getComponent(0).isVisible());
            assertSame(edit, actions.getComponent(1));
            assertTrue(actions.getComponent(0) instanceof JLabel);
            DsButton search = (DsButton) actions.getComponent(2);
            DsButton pin = (DsButton) actions.getComponent(3);
            DsButton close = (DsButton) actions.getComponent(4);
            assertEquals("Search plan", search.getAccessibleContext().getAccessibleName());
            assertEquals("Keep open after sending", pin.getAccessibleContext().getAccessibleName());
            assertEquals("Close plan peek", close.getAccessibleContext().getAccessibleName());
            assertEquals(2, livePlan.getParent().getComponentCount());
            assertSame(livePlan, livePlan.getParent().getComponent(0));

            Rectangle headerBounds = new Rectangle(0, 0, header.getWidth(), header.getHeight());
            for (DsButton button : List.of(edit, search, pin, close)) {
                Rectangle buttonBounds = SwingUtilities.convertRectangle(
                        button.getParent(), button.getBounds(), header);
                assertTrue(headerBounds.contains(buttonBounds),
                        button.getText() + " must stay inside the header");
            }
        });
    }

    @Test
    void markerColumnIsReservedOnlyForPreviewAndTreeIndentsStayCompact() throws Exception {
        onEdt(() -> {
            PlanPeekChangesTest.Fixture fixture = PlanPeekChangesTest.fixture();
            GuiPackage gui = mock(GuiPackage.class);
            when(gui.getTreeModel()).thenReturn(fixture.model());
            when(gui.getGui(any(TestElement.class))).thenReturn(mock(JMeterGUIComponent.class));
            try (var singleton = mockStatic(GuiPackage.class)) {
                singleton.when(GuiPackage::getInstance).thenReturn(gui);
                JFrame frame = new JFrame();
                PlanPeekPanel panel = new PlanPeekPanel(() -> { }, () -> { }, () -> 440);
                frame.add(panel);
                try {
                    frame.setSize(800, 700);
                    frame.setVisible(true);
                    panel.open();
                    frame.validate();
                    JTree tree = findComponent(panel, JTree.class);

                    SwingUtilities.updateComponentTreeUI(panel);
                    frame.validate();
                    layoutDeep(panel);
                    assertTrue(tree.getUI() instanceof BasicTreeUI);
                    BasicTreeUI treeUI = (BasicTreeUI) tree.getUI();
                    assertEquals(UiTokens.SPACE_2, treeUI.getLeftChildIndent());
                    assertEquals(UiTokens.SPACE_2, treeUI.getRightChildIndent());

                    TreePath livePath = new TreePath(fixture.a().getPath());
                    int liveRowIndex = tree.getRowForPath(livePath);
                    Rectangle liveBounds = tree.getPathBounds(livePath);
                    assertNotNull(liveBounds);
                    Component liveRenderer = tree.getCellRenderer().getTreeCellRendererComponent(
                            tree, fixture.a(), false, true, false, liveRowIndex, false);
                    liveRenderer.setSize(liveBounds.width, liveBounds.height);
                    layoutDeep(liveRenderer);
                    Container livePrefix = (Container) ((Container) liveRenderer).getComponent(0);
                    assertFalse(livePrefix.getComponent(0).isVisible());
                    JLabel liveIcon = (JLabel) livePrefix.getComponent(2);
                    assertTrue(liveIcon.getX()
                                    <= UiTokens.SPACE_1 + ((JPanel) liveRenderer).getInsets().left,
                            "an unreviewed row should not reserve marker width");

                    panel.showChanges(fixture.preview());
                    frame.validate();
                    layoutDeep(panel);
                    JTree previewTree = findComponent(panel, JTree.class);
                    PlanPeekChanges.PeekRow added = rowNamed(previewTree.getModel().getRoot(), "C");
                    int addedRowIndex = previewTree.getRowForPath(new TreePath(added.getPath()));
                    Component addedRenderer = previewTree.getCellRenderer().getTreeCellRendererComponent(
                            previewTree, added, false, true, false, addedRowIndex, false);
                    Container previewPrefix = (Container) ((Container) addedRenderer).getComponent(0);
                    assertTrue(previewPrefix.getComponent(0).isVisible());
                } finally {
                    frame.dispose();
                }
            }
        });
    }

    @Test
    void previewPillOverlayAndClearPreserveTheLiveSelection() throws Exception {
        onEdt(() -> {
            PlanPeekChangesTest.Fixture fixture = PlanPeekChangesTest.fixture();
            GuiPackage gui = mock(GuiPackage.class);
            when(gui.getTreeModel()).thenReturn(fixture.model());
            when(gui.getGui(any(TestElement.class))).thenReturn(mock(JMeterGUIComponent.class));
            try (var singleton = mockStatic(GuiPackage.class)) {
                singleton.when(GuiPackage::getInstance).thenReturn(gui);
                JFrame frame = new JFrame();
                PlanPeekPanel panel = new PlanPeekPanel(() -> { }, null, () -> 440);
                frame.add(panel);
                try {
                    frame.setSize(800, 700);
                    panel.showChanges(fixture.preview());
                    frame.setVisible(true);
                    panel.open();
                    JTree tree = findComponent(panel, JTree.class);
                    assertTrue(tree.getModel() != fixture.model());
                    JLabel pill = findLabel(panel, "5 changes · not applied");
                    assertNotNull(pill);
                    assertTrue(pill.isVisible());
                    PlanPeekChanges.PeekRow changed = rowNamed(
                            tree.getModel().getRoot(), "A changed");
                    tree.setSelectionPath(new TreePath(changed.getPath()));
                    frame.validate();
                    layoutDeep(panel);
                    JScrollPane detailsPane = findDetailsScrollPane(panel);
                    JLabel changesHeader = findLabel(detailsPane, "Changes");
                    JLabel typeHeader = findLabel(detailsPane, "Type");
                    assertNotNull(changesHeader);
                    assertNotNull(typeHeader);
                    assertEquals(
                            SwingUtilities.convertPoint(typeHeader, 0, 0, panel).x,
                            SwingUtilities.convertPoint(changesHeader, 0, 0, panel).x);
                    assertTrue(hasText(panel, "A"));
                    assertTrue(hasText(panel, "A changed"));
                    assertTrue(hasText(panel, "/a"));
                    assertTrue(hasText(panel, "/changed"));
                    assertTrue(hasLabel(panel, "Moved to"));
                    assertTrue(hasText(panel, "Test Plan › Second Group, position 2"));
                    assertFalse(hasText(panel, "Hidden root"));
                    JTextPane nameChange = findTextPaneContaining(panel, "A → A changed");
                    assertNotNull(nameChange);
                    StyledDocument nameValues = nameChange.getStyledDocument();
                    assertTrue(StyleConstants.isStrikeThrough(
                            nameValues.getCharacterElement(0).getAttributes()));
                    assertEquals(ThemeColors.error(), StyleConstants.getForeground(
                            nameValues.getCharacterElement(0).getAttributes()));
                    int afterStart = nameChange.getText().indexOf("A changed");
                    assertEquals(ThemeColors.success(), StyleConstants.getForeground(
                            nameValues.getCharacterElement(afterStart).getAttributes()));

                    var previousOverlay = tree.getModel();
                    HTTPSamplerProxy liveEdit = new HTTPSamplerProxy();
                    liveEdit.setName("Live edit");
                    JMeterTreeNode liveEditNode = new JMeterTreeNode(liveEdit, fixture.model());
                    fixture.model().insertNodeInto(
                            liveEditNode, fixture.firstGroup(), fixture.firstGroup().getChildCount());
                    assertTrue(tree.getModel() != previousOverlay);
                    assertTrue(containsLiveRow(tree.getModel().getRoot(), liveEditNode));

                    var otherPreview = new org.qainsights.jmeter.ai.agent.jmeter.PlanPreview(
                            fixture.preview().changes(), fixture.liveNodes());
                    panel.clearChanges(otherPreview);
                    assertTrue(tree.getModel() != fixture.model());
                    panel.clearChanges(fixture.preview());
                    assertSame(fixture.model(), tree.getModel());
                    assertEquals(new TreePath(fixture.a().getPath()), tree.getSelectionPath());
                    assertFalse(pill.isVisible());
                } finally {
                    frame.dispose();
                }
            }
        });
    }

    @Test
    void addedRowsDisableEditingAndMarkersRenderWithSemanticGlyphs() throws Exception {
        onEdt(() -> {
            PlanPeekChangesTest.Fixture fixture = PlanPeekChangesTest.fixture();
            GuiPackage gui = mock(GuiPackage.class);
            when(gui.getTreeModel()).thenReturn(fixture.model());
            when(gui.getGui(any(TestElement.class))).thenReturn(mock(JMeterGUIComponent.class));
            try (var singleton = mockStatic(GuiPackage.class)) {
                singleton.when(GuiPackage::getInstance).thenReturn(gui);
                JFrame frame = new JFrame();
                PlanPeekPanel panel = new PlanPeekPanel(() -> { }, () -> { }, () -> 440);
                frame.add(panel);
                try {
                    frame.setSize(800, 700);
                    frame.setVisible(true);
                    panel.open();
                    panel.showChanges(fixture.preview());
                    JTree tree = findComponent(panel, JTree.class);
                    PlanPeekChanges.PeekRow added = rowNamed(tree.getModel().getRoot(), "C");
                    tree.setSelectionPath(new TreePath(added.getPath()));
                    var edit = findButtonByText(panel, "Edit in IDE");
                    assertFalse(edit.isEnabled());
                    assertEquals("Not in the plan until you accept.", edit.getToolTipText());
                    assertTrue(hasText(panel, "Added by this review, not applied yet."));
                    assertTrue(hasLabel(panel, "Changes"));
                    assertTrue(hasText(panel, "/c"));

                    int addedIndex = tree.getRowForPath(new TreePath(added.getPath()));
                    Component addedRenderer = tree.getCellRenderer().getTreeCellRendererComponent(
                            tree, added, false, true, false, addedIndex, false);
                    JPanel addedRow = (JPanel) addedRenderer;
                    assertTrue(addedRow.isOpaque());
                    assertNotEquals(ThemeColors.canvas(), addedRow.getBackground());
                    int markerWidth = findLabel(addedRenderer, "+").getPreferredSize().width;
                    addedRow.setSize(500, 32);
                    layoutDeep(addedRow);
                    BufferedImage markerImage = new BufferedImage(500, 32, BufferedImage.TYPE_INT_ARGB);
                    var markerGraphics = markerImage.createGraphics();
                    try {
                        addedRow.paint(markerGraphics);
                    } finally {
                        markerGraphics.dispose();
                    }
                    Color tint = ThemeColors.blend(ThemeColors.success(), ThemeColors.canvas(), 0.16f);
                    int paintedBackground = markerImage.getRGB(450, 16);
                    assertEquals(tint.getRGB(), paintedBackground);
                    assertNotEquals(ThemeColors.canvas().getRGB(), paintedBackground);
                    Component selectedAddedRenderer = tree.getCellRenderer()
                            .getTreeCellRendererComponent(tree, added, true, true, false, addedIndex, false);
                    assertEquals(ThemeColors.selectedBackground(), selectedAddedRenderer.getBackground());
                    JPanel unchangedRenderer = (JPanel) renderer(
                            tree, rowForLive(tree.getModel().getRoot(), fixture.plan()));
                    assertFalse(unchangedRenderer.isOpaque());

                    PlanPeekChanges.PeekRow removed = rowNamed(tree.getModel().getRoot(), "B");
                    int removedIndex = tree.getRowForPath(new TreePath(removed.getPath()));
                    Component removedRenderer = tree.getCellRenderer().getTreeCellRendererComponent(
                            tree, removed, false, true, false, removedIndex, false);
                    assertNotNull(findLabel(removedRenderer, "−"));
                    JLabel removedName = findLabel(removedRenderer, "B");
                    assertTrue(((PlanPeekPanel.StrikeLabel) removedName).isStrikethrough());
                    assertEquals(markerWidth,
                            findLabel(removedRenderer, "−").getPreferredSize().width);

                    PlanPeekChanges.PeekRow changed = rowNamed(tree.getModel().getRoot(), "A changed");
                    Component changedRenderer = renderer(tree, changed);
                    assertNotNull(findLabel(changedRenderer, "~"));
                    PlanPeekChanges.PeekRow moved = rowNamed(tree.getModel().getRoot(), "Moved");
                    Component movedRenderer = renderer(tree, moved);
                    assertNotNull(findLabel(movedRenderer, "↕"));
                    tree.setSelectionPath(new TreePath(moved.getPath()));
                    assertTrue(hasLabel(panel, "Moved to"));
                    assertTrue(hasText(panel, "Test Plan › First Group, position 3"));
                } finally {
                    frame.dispose();
                }
            }
        });
    }

    @Test
    void markedRowsPaintBlendedTintsInDarculaAndLight() throws Exception {
        var previousTheme = LafManager.getTheme();
        var previousLaf = UIManager.getLookAndFeel();
        Object previousPanelBackground = UIManager.put("Panel.background", null);
        Object previousTextPaneBackground = UIManager.put("TextPane.background", null);
        try {
            for (boolean dark : List.of(true, false)) {
                onEdt(() -> {
                    LafManager.install(dark ? new DarculaTheme() : new IntelliJTheme());
                    assertEquals(dark, ThemeColors.isDark());
                    PlanPeekChangesTest.Fixture fixture = PlanPeekChangesTest.fixture();
                    GuiPackage gui = mock(GuiPackage.class);
                    when(gui.getTreeModel()).thenReturn(fixture.model());
                    when(gui.getGui(any(TestElement.class))).thenReturn(mock(JMeterGUIComponent.class));
                    try (var singleton = mockStatic(GuiPackage.class)) {
                        singleton.when(GuiPackage::getInstance).thenReturn(gui);
                        PlanPeekPanel panel = new PlanPeekPanel(() -> { }, () -> { }, () -> 440);
                        JFrame frame = new JFrame();
                        frame.add(panel);
                        try {
                            frame.setSize(800, 700);
                            frame.setVisible(true);
                            panel.open();
                            panel.showChanges(fixture.preview());
                            JTree tree = findComponent(panel, JTree.class);
                            assertEquals(ThemeColors.canvas(), tree.getBackground());
                            frame.validate();
                            layoutDeep(panel);
                            PlanPeekChanges.PeekRow added = rowNamed(tree.getModel().getRoot(), "C");
                            int rowIndex = tree.getRowForPath(new TreePath(added.getPath()));
                            assertTrue(rowIndex >= 0);
                            tree.clearSelection();
                            Component renderer = tree.getCellRenderer().getTreeCellRendererComponent(
                                    tree, added, false, true, false, rowIndex, false);
                            renderer.setSize(500, 32);
                            layoutDeep(renderer);
                            BufferedImage image = new BufferedImage(500, 32, BufferedImage.TYPE_INT_ARGB);
                            var graphics = image.createGraphics();
                            try {
                                renderer.paint(graphics);
                            } finally {
                                graphics.dispose();
                            }
                            Color canvas = ThemeColors.canvas();
                            int paintedBackground = image.getRGB(450, 16);
                            assertNotEquals(canvas.getRGB(), paintedBackground);
                            assertEquals(ThemeColors.blend(
                                    ThemeColors.success(), canvas, dark ? 0.22f : 0.16f).getRGB(),
                                    paintedBackground);
                            Rectangle rowBounds = tree.getRowBounds(rowIndex);
                            assertNotNull(rowBounds);
                            BufferedImage treeImage = new BufferedImage(
                                    tree.getWidth(), tree.getHeight(), BufferedImage.TYPE_INT_ARGB);
                            var treeGraphics = treeImage.createGraphics();
                            try {
                                tree.paint(treeGraphics);
                            } finally {
                                treeGraphics.dispose();
                            }
                            int expectedTint = ThemeColors.blend(
                                    ThemeColors.success(), canvas, dark ? 0.22f : 0.16f).getRGB();
                            boolean foundTint = false;
                            for (int y = rowBounds.y + 1;
                                    y < rowBounds.y + rowBounds.height - 1 && !foundTint; y++) {
                                for (int x = Math.max(0, rowBounds.x);
                                        x < Math.min(treeImage.getWidth(), rowBounds.x + rowBounds.width); x++) {
                                    if (treeImage.getRGB(x, y) == expectedTint) {
                                        foundTint = true;
                                        break;
                                    }
                                }
                            }
                            assertTrue(foundTint);
                        } finally {
                            frame.dispose();
                        }
                    }
                });
            }
        } finally {
            onEdt(() -> {
                LafManager.setTheme(previousTheme);
                try {
                    UIManager.setLookAndFeel(previousLaf);
                } catch (javax.swing.UnsupportedLookAndFeelException exception) {
                    throw new AssertionError(exception);
                }
                UIManager.put("Panel.background", previousPanelBackground);
                UIManager.put("TextPane.background", previousTextPaneBackground);
            });
        }
    }

    @Test
    void themeChangedWhilePeekIsClosedIsAppliedOnReopen() throws Exception {
        var previousTheme = LafManager.getTheme();
        var previousLaf = UIManager.getLookAndFeel();
        Object previousPanelBackground = UIManager.put("Panel.background", null);
        Object previousTextPaneBackground = UIManager.put("TextPane.background", null);
        try {
            onEdt(() -> {
                LafManager.install(new DarculaTheme());
                PlanPeekChangesTest.Fixture fixture = PlanPeekChangesTest.fixture();
                GuiPackage gui = mock(GuiPackage.class);
                when(gui.getTreeModel()).thenReturn(fixture.model());
                when(gui.getGui(any(TestElement.class))).thenReturn(mock(JMeterGUIComponent.class));
                try (var singleton = mockStatic(GuiPackage.class)) {
                    singleton.when(GuiPackage::getInstance).thenReturn(gui);
                    PlanPeekPanel panel = new PlanPeekPanel(() -> { }, () -> { }, () -> 440);
                    JFrame frame = new JFrame();
                    frame.add(panel);
                    try {
                        frame.setSize(800, 700);
                        frame.setVisible(true);
                        Color dark = panel.getBackground();
                        frame.remove(panel);

                        LafManager.install(new IntelliJTheme());
                        frame.add(panel);
                        frame.validate();

                        assertNotEquals(dark, ThemeColors.canvas());
                        assertEquals(ThemeColors.canvas(), panel.getBackground());
                        assertEquals(ThemeColors.foreground(), findLabel(panel, "Test plan").getForeground());

                        JTree tree = findComponent(panel, JTree.class);
                        TreePath path = new TreePath(fixture.a().getPath());
                        Component row = tree.getCellRenderer().getTreeCellRendererComponent(
                                tree, fixture.a(), true, false, true, tree.getRowForPath(path), true);
                        Color selection = new Color(0x2675BF);
                        row.setBackground(selection);
                        PlanPeekPanel.StrikeLabel name =
                                findComponent((Container) row, PlanPeekPanel.StrikeLabel.class);
                        assertTrue(ThemeColors.contrastRatio(name.getForeground(), selection) >= 4.5);
                    } finally {
                        frame.dispose();
                    }
                }
            });
        } finally {
            onEdt(() -> {
                LafManager.setTheme(previousTheme);
                try {
                    UIManager.setLookAndFeel(previousLaf);
                } catch (javax.swing.UnsupportedLookAndFeelException exception) {
                    throw new AssertionError(exception);
                }
                UIManager.put("Panel.background", previousPanelBackground);
                UIManager.put("TextPane.background", previousTextPaneBackground);
            });
        }
    }

    @Test
    void searchStaysCollapsedUntilTheIconOpensItAndClosingRestoresThePlan() throws Exception {
        onEdt(() -> {
            PlanPeekChangesTest.Fixture fixture = PlanPeekChangesTest.fixture();
            GuiPackage gui = mock(GuiPackage.class);
            when(gui.getTreeModel()).thenReturn(fixture.model());
            when(gui.getGui(any(TestElement.class))).thenReturn(mock(JMeterGUIComponent.class));
            try (var singleton = mockStatic(GuiPackage.class)) {
                singleton.when(GuiPackage::getInstance).thenReturn(gui);
                JFrame frame = new JFrame();
                AtomicReference<Boolean> closed = new AtomicReference<>(false);
                PlanPeekPanel panel = new PlanPeekPanel(() -> closed.set(true), () -> { }, () -> 440);
                frame.add(panel);
                try {
                    frame.setSize(480, 760);
                    frame.setVisible(true);
                    panel.open();
                    JTextField field = findComponent(panel, JTextField.class);
                    JTree tree = findComponent(panel, JTree.class);
                    assertFalse(field.isShowing());

                    findButtonByAccessibleName(panel, "Search plan").doClick(0);
                    assertTrue(field.isShowing());
                    field.setText("/a");
                    assertNotEquals(fixture.model(), tree.getModel());

                    var escape = panel.getActionMap().get("closePlanPeek");
                    escape.actionPerformed(null);
                    assertFalse(field.isShowing());
                    assertEquals("", field.getText());
                    assertSame(fixture.model(), tree.getModel());
                    assertFalse(closed.get());

                    escape.actionPerformed(null);
                    assertTrue(closed.get());
                } finally {
                    frame.dispose();
                }
            }
        });
    }

    @Test
    void deferredJavaClientDefaultsAreShownWithoutPropertyChanges() throws Exception {
        onEdt(() -> {
            PlanPeekChangesTest.Fixture fixture = PlanPeekChangesTest.fixture();
            NodeChange original = fixture.preview().changes().groups().stream()
                    .flatMap(group -> group.nodes().stream())
                    .filter(change -> "A changed".equals(change.name()))
                    .findFirst()
                    .orElseThrow();
            NodeChange deferredJavaChange = new NodeChange(
                    original.id(), Set.of(Kind.CHANGED), "Java Request", "JavaSampler",
                    original.before(), original.before(), original.beforePath(), original.beforePath(),
                    List.of(), List.of("Custom Java client"));
            PlanPreview preview = new PlanPreview(
                    new PlanChangeSet(List.of(new Group(
                            deferredJavaChange.id(), List.of(deferredJavaChange), Set.of()))),
                    fixture.liveNodes());
            GuiPackage gui = mock(GuiPackage.class);
            when(gui.getTreeModel()).thenReturn(fixture.model());
            when(gui.getGui(any(TestElement.class))).thenReturn(mock(JMeterGUIComponent.class));
            try (var singleton = mockStatic(GuiPackage.class)) {
                singleton.when(GuiPackage::getInstance).thenReturn(gui);
                JFrame frame = new JFrame();
                PlanPeekPanel panel = new PlanPeekPanel(() -> { }, null, () -> 440);
                frame.add(panel);
                try {
                    frame.setSize(800, 700);
                    panel.showChanges(preview);
                    frame.setVisible(true);
                    panel.open();
                    JTree tree = findComponent(panel, JTree.class);
                    PlanPeekChanges.PeekRow javaRequest = rowNamed(
                            tree.getModel().getRoot(), "Java Request");
                    tree.setSelectionPath(new TreePath(javaRequest.getPath()));
                    frame.validate();
                    layoutDeep(panel);

                    JLabel parametersLabel = findLabel(
                            panel, PlanReviewCard.JAVA_REQUEST_PARAMETERS_LABEL);
                    assertNotNull(parametersLabel);
                    assertTrue(parametersLabel.isShowing());
                    JTextPane notice = findTextPaneContaining(
                            panel, PlanReviewCard.JAVA_REQUEST_PARAMETERS_NOTICE);
                    assertNotNull(notice);
                    assertEquals(ThemeColors.secondaryText(), notice.getForeground());
                } finally {
                    frame.dispose();
                }
            }
        });
    }

    @Test
    void deepTreeRowsUseViewportWidthAndGrowWhenWidened() throws Exception {
        onEdt(() -> {
            JMeterTreeModel model = new JMeterTreeModel(new TestPlan("Test Plan"));
            JMeterTreeNode root = (JMeterTreeNode) model.getRoot();
            JMeterTreeNode plan = (JMeterTreeNode) root.getChildAt(0);
            ThreadGroup groupElement = new ThreadGroup();
            groupElement.setNumThreads(4);
            groupElement.setRampUp(3);
            LoopController loop = new LoopController();
            loop.setLoops(2);
            groupElement.setSamplerController(loop);
            JMeterTreeNode group = new JMeterTreeNode(groupElement, model);
            model.insertNodeInto(group, plan, plan.getChildCount());

            HTTPSamplerProxy sampler = new HTTPSamplerProxy();
            sampler.setName("Small request name");
            sampler.setPath("/" + "segment/".repeat(90));
            JMeterTreeNode request = new JMeterTreeNode(sampler, model);
            model.insertNodeInto(request, group, group.getChildCount());

            GuiPackage gui = mock(GuiPackage.class);
            when(gui.getTreeModel()).thenReturn(model);
            when(gui.getGui(any(TestElement.class))).thenReturn(mock(JMeterGUIComponent.class));
            try (var singleton = mockStatic(GuiPackage.class)) {
                singleton.when(GuiPackage::getInstance).thenReturn(gui);
                JFrame frame = new JFrame();
                frame.setDefaultCloseOperation(JFrame.DISPOSE_ON_CLOSE);
                PlanPeekPanel panel = new PlanPeekPanel(() -> { }, null, () -> 440);
                frame.add(panel);
                try {
                    frame.setSize(600, 700);
                    frame.setVisible(true);
                    panel.open();
                    frame.validate();

                    JTree tree = findComponent(panel, JTree.class);
                    JViewport viewport = findComponent(panel, JViewport.class);
                    assertNotNull(tree);
                    assertNotNull(viewport);
                    TreePath path = new TreePath(request.getPath());
                    Rectangle narrow = tree.getPathBounds(path);
                    assertNotNull(narrow);
                    assertTrue(narrow.width <= viewport.getExtentSize().width - narrow.x,
                            "deep row must fit the viewport after its tree indent");

                    frame.setSize(1300, 700);
                    frame.validate();
                    tree.revalidate();
                    tree.repaint();
                    Rectangle wide = tree.getPathBounds(path);
                    assertNotNull(wide);
                    assertTrue(wide.width <= viewport.getExtentSize().width - wide.x,
                            "deep row must still fit after widening");
                    assertTrue(wide.width > narrow.width,
                            "deep row should use the newly available viewport width");
                } finally {
                    frame.dispose();
                }
            }
        });
    }

    @Test
    void rowSummaryDisplaysFullyWhenItFits() throws Exception {
        onEdt(() -> {
            JMeterTreeModel model = new JMeterTreeModel(new TestPlan("Test Plan"));
            JMeterTreeNode root = (JMeterTreeNode) model.getRoot();
            JMeterTreeNode plan = (JMeterTreeNode) root.getChildAt(0);
            ThreadGroup groupElement = new ThreadGroup();
            groupElement.setNumThreads(4);
            groupElement.setRampUp(3);
            LoopController loop = new LoopController();
            loop.setLoops(2);
            groupElement.setSamplerController(loop);
            JMeterTreeNode group = new JMeterTreeNode(groupElement, model);
            model.insertNodeInto(group, plan, plan.getChildCount());

            GuiPackage gui = mock(GuiPackage.class);
            when(gui.getTreeModel()).thenReturn(model);
            when(gui.getGui(any(TestElement.class))).thenReturn(mock(JMeterGUIComponent.class));
            try (var singleton = mockStatic(GuiPackage.class)) {
                singleton.when(GuiPackage::getInstance).thenReturn(gui);
                JFrame frame = new JFrame();
                frame.setDefaultCloseOperation(JFrame.DISPOSE_ON_CLOSE);
                PlanPeekPanel panel = new PlanPeekPanel(() -> { }, null, () -> 440);
                frame.add(panel);
                try {
                    frame.setSize(800, 700);
                    frame.setVisible(true);
                    panel.open();
                    frame.validate();

                    JTree tree = findComponent(panel, JTree.class);
                    TreePath path = new TreePath(group.getPath());
                    int row = tree.getRowForPath(path);
                    Component renderer = tree.getCellRenderer().getTreeCellRendererComponent(
                            tree, group, false, true, false, row, false);
                    Rectangle bounds = tree.getPathBounds(path);
                    renderer.setSize(bounds.width, bounds.height);
                    layoutDeep(renderer);

                    String expected = PlanPeekDetails.summary(groupElement);
                    JLabel summary = findLabel(renderer, expected);
                    assertNotNull(summary);
                    FontMetrics metrics = summary.getFontMetrics(summary.getFont());
                    assertTrue(metrics.stringWidth(expected) <= summary.getWidth(),
                            "the summary must not be ellipsized while it fits");
                } finally {
                    frame.dispose();
                }
            }
        });
    }

    @Test
    void htmlWhileConditionIsDisplayedAndTippedAsPlainText() throws Exception {
        onEdt(() -> {
            JMeterTreeModel model = new JMeterTreeModel(new TestPlan("Test Plan"));
            JMeterTreeNode root = (JMeterTreeNode) model.getRoot();
            JMeterTreeNode plan = (JMeterTreeNode) root.getChildAt(0);
            ThreadGroup groupElement = new ThreadGroup();
            groupElement.setSamplerController(new LoopController());
            JMeterTreeNode group = new JMeterTreeNode(groupElement, model);
            model.insertNodeInto(group, plan, plan.getChildCount());

            String condition = "<html><img src='http://example.invalid/x'>";
            WhileController controller = new WhileController();
            controller.setCondition(condition);
            JMeterTreeNode whileNode = new JMeterTreeNode(controller, model);
            model.insertNodeInto(whileNode, group, group.getChildCount());

            GuiPackage gui = mock(GuiPackage.class);
            when(gui.getTreeModel()).thenReturn(model);
            when(gui.getGui(any(TestElement.class))).thenReturn(mock(JMeterGUIComponent.class));
            try (var singleton = mockStatic(GuiPackage.class)) {
                singleton.when(GuiPackage::getInstance).thenReturn(gui);
                JFrame frame = new JFrame();
                frame.setDefaultCloseOperation(JFrame.DISPOSE_ON_CLOSE);
                PlanPeekPanel panel = new PlanPeekPanel(() -> { }, null, () -> 440);
                frame.add(panel);
                try {
                    frame.setSize(800, 700);
                    frame.setVisible(true);
                    panel.open();
                    frame.validate();

                    JTree tree = findComponent(panel, JTree.class);
                    assertFalse(tree.isEditable());
                    TreePath path = new TreePath(whileNode.getPath());
                    int row = tree.getRowForPath(path);
                    Component renderer = tree.getCellRenderer().getTreeCellRendererComponent(
                            tree, whileNode, false, true, true, row, false);
                    JLabel summary = findLabel(renderer, PlanPeekPanel.plainText(condition));
                    assertNotNull(summary);
                    assertEquals(Boolean.TRUE, summary.getClientProperty("html.disable"));
                    assertFalse(BasicHTML.isHTMLString(summary.getToolTipText()));
                } finally {
                    frame.dispose();
                }
            }
        });
    }

    @Test
    void preferredWidthReservesSidebarAndChatMinimum() throws Exception {
        onEdt(() -> {
            JPanel parent = new JPanel();
            parent.setSize(600, 700);
            PlanPeekPanel panel = new PlanPeekPanel(() -> { }, null, () -> 190 + 250);
            parent.add(panel);
            int availableWidth = parent.getWidth() - 190 - 250;
            int preferredWidth = panel.getPreferredSize().width;
            assertEquals(0, preferredWidth);
            assertTrue(preferredWidth <= availableWidth);

            parent.setSize(1400, 700);
            assertEquals(380, panel.getPreferredSize().width);
        });
    }

    @Test
    void openingCollapsedPeekKeepsFocusOffTheTree() throws Exception {
        onEdt(() -> {
            JMeterTreeModel model = new JMeterTreeModel(new TestPlan("Test Plan"));
            GuiPackage gui = mock(GuiPackage.class);
            when(gui.getTreeModel()).thenReturn(model);
            when(gui.getGui(any(TestElement.class))).thenReturn(mock(JMeterGUIComponent.class));
            AtomicBoolean composerFocused = new AtomicBoolean();
            try (var singleton = mockStatic(GuiPackage.class)) {
                singleton.when(GuiPackage::getInstance).thenReturn(gui);
                JFrame frame = new JFrame();
                frame.setDefaultCloseOperation(JFrame.DISPOSE_ON_CLOSE);
                PlanPeekPanel panel = new PlanPeekPanel(
                        () -> { }, null, () -> 440, () -> composerFocused.set(true));
                frame.add(panel);
                try {
                    frame.setSize(600, 700);
                    frame.setVisible(true);
                    panel.open();
                    frame.validate();

                    JTree tree = findComponent(panel, JTree.class);
                    assertEquals(0, panel.getPreferredSize().width);
                    assertTrue(composerFocused.get());
                    assertFalse(tree.isFocusOwner());
                } finally {
                    frame.dispose();
                }
            }
        });
    }

    @Test
    void possibleCsvHeaderSourceIsShownInWarningColor() throws Exception {
        onEdt(() -> {
            JMeterTreeModel model = new JMeterTreeModel(new TestPlan("Test Plan"));
            JMeterTreeNode root = (JMeterTreeNode) model.getRoot();
            JMeterTreeNode plan = (JMeterTreeNode) root.getChildAt(0);
            ThreadGroup groupElement = new ThreadGroup();
            groupElement.setSamplerController(new LoopController());
            JMeterTreeNode group = new JMeterTreeNode(groupElement, model);
            model.insertNodeInto(group, plan, plan.getChildCount());

            CSVDataSet csv = new CSVDataSet();
            csv.setName("CSV users");
            csv.setVariableNames("");
            model.insertNodeInto(new JMeterTreeNode(csv, model), group, group.getChildCount());
            HTTPSamplerProxy sampler = new HTTPSamplerProxy();
            sampler.setPath("/${account}");
            JMeterTreeNode request = new JMeterTreeNode(sampler, model);
            model.insertNodeInto(request, group, group.getChildCount());

            GuiPackage gui = mock(GuiPackage.class);
            when(gui.getTreeModel()).thenReturn(model);
            when(gui.getGui(any(TestElement.class))).thenReturn(mock(JMeterGUIComponent.class));
            try (var singleton = mockStatic(GuiPackage.class)) {
                singleton.when(GuiPackage::getInstance).thenReturn(gui);
                JFrame frame = new JFrame();
                frame.setDefaultCloseOperation(JFrame.DISPOSE_ON_CLOSE);
                PlanPeekPanel panel = new PlanPeekPanel(() -> { }, null, () -> 440);
                frame.add(panel);
                try {
                    frame.setSize(800, 700);
                    frame.setVisible(true);
                    panel.open();
                    JTree tree = findComponent(panel, JTree.class);
                    tree.setSelectionPath(new TreePath(request.getPath()));
                    frame.validate();

                    JLabel source = findLabel(panel, "possibly from CSV users header");
                    assertNotNull(source);
                    assertEquals(ThemeColors.warning(), source.getForeground());
                } finally {
                    frame.dispose();
                }
            }
        });
    }

    @Test
    void longDetailsScrollWithoutDisplacingTreeAndShortDetailsNeedNoScrollbar() throws Exception {
        onEdt(() -> {
            JMeterTreeModel model = new JMeterTreeModel(new TestPlan("Test Plan"));
            JMeterTreeNode root = (JMeterTreeNode) model.getRoot();
            JMeterTreeNode plan = (JMeterTreeNode) root.getChildAt(0);
            ThreadGroup groupElement = new ThreadGroup();
            groupElement.setSamplerController(new LoopController());
            JMeterTreeNode group = new JMeterTreeNode(groupElement, model);
            model.insertNodeInto(group, plan, plan.getChildCount());

            StringBuilder pathValue = new StringBuilder("/");
            for (int i = 0; i < 30; i++) {
                if (i > 0) {
                    pathValue.append('/');
                }
                pathValue.append("${variable").append(i).append('}');
            }
            HTTPSamplerProxy sampler = new HTTPSamplerProxy();
            sampler.setPath(pathValue.toString());
            JMeterTreeNode request = new JMeterTreeNode(sampler, model);
            model.insertNodeInto(request, group, group.getChildCount());

            GuiPackage gui = mock(GuiPackage.class);
            when(gui.getTreeModel()).thenReturn(model);
            when(gui.getGui(any(TestElement.class))).thenReturn(mock(JMeterGUIComponent.class));
            try (var singleton = mockStatic(GuiPackage.class)) {
                singleton.when(GuiPackage::getInstance).thenReturn(gui);
                JFrame frame = new JFrame();
                frame.setDefaultCloseOperation(JFrame.DISPOSE_ON_CLOSE);
                PlanPeekPanel panel = new PlanPeekPanel(() -> { }, null, () -> 440);
                frame.add(panel);
                try {
                    frame.setSize(800, 700);
                    frame.setVisible(true);
                    panel.open();
                    JTree tree = findComponent(panel, JTree.class);
                    JScrollPane detailsScroll = findDetailsScrollPane(panel);
                    JViewport treeViewport = findComponent(panel, JViewport.class);
                    tree.setSelectionPath(new TreePath(request.getPath()));
                    frame.validate();

                    assertNotNull(detailsScroll);
                    assertTrue(treeViewport.getExtentSize().height >= 120,
                            "long details must leave a reasonable tree viewport");
                    assertTrue(detailsScroll.getVerticalScrollBar().isVisible(),
                            "long details should be reachable in their own scroll pane");

                    tree.setSelectionPath(new TreePath(group.getPath()));
                    frame.validate();
                    assertFalse(detailsScroll.getVerticalScrollBar().isVisible(),
                            "short details should not show a vertical scrollbar");
                } finally {
                    frame.dispose();
                }
            }
        });
    }

    @Test
    void longVariableSourceDoesNotWidenDetailsAndRequestTextWrapsToViewport() throws Exception {
        onEdt(() -> {
            JMeterTreeModel model = new JMeterTreeModel(new TestPlan("Test Plan"));
            JMeterTreeNode root = (JMeterTreeNode) model.getRoot();
            JMeterTreeNode plan = (JMeterTreeNode) root.getChildAt(0);
            ThreadGroup groupElement = new ThreadGroup();
            groupElement.setSamplerController(new LoopController());
            JMeterTreeNode group = new JMeterTreeNode(groupElement, model);
            model.insertNodeInto(group, plan, plan.getChildCount());

            String sourceName = "csv".repeat(67);
            CSVDataSet csv = new CSVDataSet();
            csv.setName(sourceName);
            csv.setProperty("variableNames", "account");
            model.insertNodeInto(new JMeterTreeNode(csv, model), group, group.getChildCount());
            HTTPSamplerProxy sampler = new HTTPSamplerProxy();
            sampler.setPath("/" + "segment".repeat(30) + "/${account}");
            JMeterTreeNode request = new JMeterTreeNode(sampler, model);
            model.insertNodeInto(request, group, group.getChildCount());

            GuiPackage gui = mock(GuiPackage.class);
            when(gui.getTreeModel()).thenReturn(model);
            when(gui.getGui(any(TestElement.class))).thenReturn(mock(JMeterGUIComponent.class));
            try (var singleton = mockStatic(GuiPackage.class)) {
                singleton.when(GuiPackage::getInstance).thenReturn(gui);
                JFrame frame = new JFrame();
                frame.setDefaultCloseOperation(JFrame.DISPOSE_ON_CLOSE);
                PlanPeekPanel panel = new PlanPeekPanel(() -> { }, null, () -> 440);
                frame.add(panel);
                try {
                    frame.setSize(800, 700);
                    frame.setVisible(true);
                    panel.open();
                    JTree tree = findComponent(panel, JTree.class);
                    tree.setSelectionPath(new TreePath(request.getPath()));
                    frame.validate();

                    JScrollPane detailsScroll = findDetailsScrollPane(panel);
                    JViewport viewport = detailsScroll.getViewport();
                    assertTrue(viewport.getView().getWidth() <= viewport.getExtentSize().width);
                    JLabel source = findLabel(panel, sourceName);
                    assertNotNull(source);
                    assertEquals(PlanPeekPanel.plainText(sourceName), source.getToolTipText());
                    assertTrue(source.getWidth() < source.getFontMetrics(source.getFont())
                            .stringWidth(source.getText()));

                    String requestUrl = PlanPeekDetails.of(request, root).url();
                    JTextArea requestArea = findTextArea(panel, requestUrl);
                    assertNotNull(requestArea);
                    assertTrue(requestArea.getWidth() <= viewport.getExtentSize().width);
                } finally {
                    frame.dispose();
                }
            }
        });
    }

    @Test
    void shortDetailsRemainFullyVisibleAfterNarrowThenWideResize() throws Exception {
        onEdt(() -> {
            JMeterTreeModel model = new JMeterTreeModel(new TestPlan("Test Plan"));
            JMeterTreeNode root = (JMeterTreeNode) model.getRoot();
            JMeterTreeNode plan = (JMeterTreeNode) root.getChildAt(0);
            ThreadGroup groupElement = new ThreadGroup();
            groupElement.setSamplerController(new LoopController());
            JMeterTreeNode group = new JMeterTreeNode(groupElement, model);
            model.insertNodeInto(group, plan, plan.getChildCount());

            HTTPSamplerProxy longSampler = new HTTPSamplerProxy();
            longSampler.setPath("/" + "long-segment/".repeat(40));
            JMeterTreeNode longRequest = new JMeterTreeNode(longSampler, model);
            model.insertNodeInto(longRequest, group, group.getChildCount());
            HTTPSamplerProxy shortSampler = new HTTPSamplerProxy();
            shortSampler.setPath("/short");
            JMeterTreeNode shortRequest = new JMeterTreeNode(shortSampler, model);
            model.insertNodeInto(shortRequest, group, group.getChildCount());

            GuiPackage gui = mock(GuiPackage.class);
            when(gui.getTreeModel()).thenReturn(model);
            when(gui.getGui(any(TestElement.class))).thenReturn(mock(JMeterGUIComponent.class));
            try (var singleton = mockStatic(GuiPackage.class)) {
                singleton.when(GuiPackage::getInstance).thenReturn(gui);
                JFrame frame = new JFrame();
                frame.setDefaultCloseOperation(JFrame.DISPOSE_ON_CLOSE);
                PlanPeekPanel panel = new PlanPeekPanel(() -> { }, null, () -> 440);
                frame.add(panel);
                try {
                    frame.setSize(600, 700);
                    frame.setVisible(true);
                    panel.open();
                    frame.validate();
                    layoutDeep(panel);

                    frame.setSize(1400, 700);
                    frame.validate();
                    layoutDeep(panel);
                    JTree tree = findComponent(panel, JTree.class);
                    tree.setSelectionPath(new TreePath(longRequest.getPath()));
                    frame.validate();
                    layoutDeep(panel);
                    tree.setSelectionPath(new TreePath(shortRequest.getPath()));
                    frame.validate();
                    layoutDeep(panel);

                    JScrollPane detailsScroll = findDetailsScrollPane(panel);
                    JViewport viewport = detailsScroll.getViewport();
                    Component details = viewport.getView();
                    assertFalse(detailsScroll.getVerticalScrollBar().isVisible(),
                            "short details should not keep the long details scrollbar");
                    assertTrue(viewport.getExtentSize().height >= details.getPreferredSize().height,
                            "short details should fit in the viewport at the resized width");
                } finally {
                    frame.dispose();
                }
            }
        });
    }

    @Test
    void detailsRemainSizedAfterChatLayoutNarrowToWideResize() throws Exception {
        onEdt(() -> {
            JMeterTreeModel model = new JMeterTreeModel(new TestPlan("Test Plan"));
            JMeterTreeNode root = (JMeterTreeNode) model.getRoot();
            JMeterTreeNode plan = (JMeterTreeNode) root.getChildAt(0);
            ThreadGroup groupElement = new ThreadGroup();
            groupElement.setSamplerController(new LoopController());
            JMeterTreeNode group = new JMeterTreeNode(groupElement, model);
            model.insertNodeInto(group, plan, plan.getChildCount());

            ConfigTestElement defaults = new ConfigTestElement();
            defaults.setProperty(TestElement.GUI_CLASS, HttpDefaultsGui.class.getName());
            defaults.setProperty(HTTPSamplerBase.PATH, "/api/v1");
            model.insertNodeInto(new JMeterTreeNode(defaults, model), group, group.getChildCount());

            StringBuilder variables = new StringBuilder();
            StringBuilder path = new StringBuilder("/");
            for (int i = 0; i < 30; i++) {
                if (i > 0) {
                    variables.append(',');
                    path.append('/');
                }
                variables.append("variable").append(i);
                path.append("${variable").append(i).append('}');
            }
            CSVDataSet csv = new CSVDataSet();
            csv.setProperty("variableNames", variables.toString());
            model.insertNodeInto(new JMeterTreeNode(csv, model), group, group.getChildCount());

            HTTPSamplerProxy longSampler = new HTTPSamplerProxy();
            longSampler.setName("Long - thirty variables");
            longSampler.setPath(path.toString());
            JMeterTreeNode longRequest = new JMeterTreeNode(longSampler, model);
            model.insertNodeInto(longRequest, group, group.getChildCount());
            HTTPSamplerProxy shortSampler = new HTTPSamplerProxy();
            shortSampler.setName("Short - inherited defaults");
            shortSampler.setProperty(HTTPSamplerBase.PATH, "");
            JMeterTreeNode shortRequest = new JMeterTreeNode(shortSampler, model);
            model.insertNodeInto(shortRequest, group, group.getChildCount());

            GuiPackage gui = mock(GuiPackage.class);
            when(gui.getTreeModel()).thenReturn(model);
            when(gui.getGui(any(TestElement.class))).thenReturn(mock(JMeterGUIComponent.class));
            try (var singleton = mockStatic(GuiPackage.class)) {
                singleton.when(GuiPackage::getInstance).thenReturn(gui);
                JFrame frame = new JFrame();
                frame.setDefaultCloseOperation(JFrame.DISPOSE_ON_CLOSE);
                JPanel layout = new JPanel(new BorderLayout());
                JPanel sidebar = new JPanel();
                sidebar.setPreferredSize(new Dimension(280, 100));
                JPanel chat = new JPanel();
                chat.setMinimumSize(new Dimension(728, 100));
                PlanPeekPanel panel = new PlanPeekPanel(() -> { }, null, () -> 1008);
                layout.add(sidebar, BorderLayout.WEST);
                layout.add(chat, BorderLayout.CENTER);
                layout.add(panel, BorderLayout.EAST);
                frame.setContentPane(layout);
                try {
                    frame.setVisible(true);
                    panel.open();
                    resizeAndValidate(frame, 1204, 1600);
                    resizeAndValidate(frame, 1600, 1600);
                    resizeAndValidate(frame, 2400, 1600);

                    JTree tree = findComponent(panel, JTree.class);
                    JScrollPane detailsScroll = findDetailsScrollPane(panel);
                    JScrollPane treeScroll = findTreeScrollPane(panel);
                    JPanel content = (JPanel) detailsScroll.getParent();
                    tree.setSelectionPath(new TreePath(longRequest.getPath()));
                    frame.validate();
                    int longDetailsPreferredHeight =
                            detailsScroll.getViewport().getView().getPreferredSize().height;
                    assertTrue(detailsScroll.getHeight() <= content.getHeight() * 0.45 + 1,
                            "long details must stay within the 45% height cap");
                    assertTrue(treeScroll.getHeight() >= content.getHeight() * 0.5,
                            "the tree must retain at least half of the content height");

                    tree.setSelectionPath(new TreePath(shortRequest.getPath()));
                    frame.validate();
                    assertFalse(detailsScroll.getVerticalScrollBar().isVisible(),
                            "short details should not need a vertical scrollbar");
                    assertTrue(detailsScroll.getViewport().getExtentSize().height
                                    >= detailsScroll.getViewport().getView().getPreferredSize().height,
                            "the viewport should fit the full short details");
                    assertTrue(longDetailsPreferredHeight
                                    > detailsScroll.getViewport().getView().getPreferredSize().height,
                            "long sampler details should be taller than inherited-default details");
                    assertPreferredSizeCallsDoNotChangeBounds(panel, detailsScroll);
                } finally {
                    frame.dispose();
                }
            }
        });
    }

    @Test
    void searchMatchCountExpandButtonsMentionAndCensus() throws Exception {
        onEdt(() -> {
            JMeterTreeModel model = new JMeterTreeModel(new TestPlan("Test Plan"));
            JMeterTreeNode root = (JMeterTreeNode) model.getRoot();
            JMeterTreeNode plan = (JMeterTreeNode) root.getChildAt(0);
            ThreadGroup groupElement = new ThreadGroup();
            groupElement.setSamplerController(new LoopController());
            JMeterTreeNode group = new JMeterTreeNode(groupElement, model);
            model.insertNodeInto(group, plan, plan.getChildCount());

            HTTPSamplerProxy login = new HTTPSamplerProxy();
            login.setName("Login Request");
            login.setMethod("POST");
            login.setPath("/login");
            JMeterTreeNode loginNode = new JMeterTreeNode(login, model);
            model.insertNodeInto(loginNode, group, group.getChildCount());

            HTTPSamplerProxy health = new HTTPSamplerProxy();
            health.setName("Health Check");
            health.setPath("/health");
            JMeterTreeNode healthNode = new JMeterTreeNode(health, model);
            model.insertNodeInto(healthNode, group, group.getChildCount());

            GuiPackage gui = mock(GuiPackage.class);
            when(gui.getTreeModel()).thenReturn(model);
            when(gui.getGui(any(TestElement.class))).thenReturn(mock(JMeterGUIComponent.class));
            try (var singleton = mockStatic(GuiPackage.class)) {
                singleton.when(GuiPackage::getInstance).thenReturn(gui);
                JFrame frame = new JFrame();
                PlanPeekPanel panel = new PlanPeekPanel(() -> { }, null, () -> 440);
                frame.add(panel);
                try {
                    frame.setSize(800, 700);
                    frame.setVisible(true);
                    panel.open();
                    frame.validate();
                    layoutDeep(panel);

                    JTree tree = findComponent(panel, JTree.class);
                    JTextField field = findComponent(panel, JTextField.class);
                    assertNotNull(tree);
                    assertNotNull(field);

                    field.setText("zzz-no-such-element");
                    layoutDeep(panel);
                    assertNotNull(findLabel(panel, "0 matches"));

                    field.setText("login");
                    layoutDeep(panel);
                    JLabel count = findLabelMatching(panel, java.util.regex.Pattern.compile("\\d+/\\d+"));
                    assertNotNull(count);
                    assertTrue(count.getText().startsWith("1/"));
                    assertNotNull(tree.getSelectionPath());

                    assertNotNull(findButtonByAccessibleName(panel, "Expand all"));
                    assertNotNull(findButtonByAccessibleName(panel, "Collapse all"));

                    AtomicReference<String> mentioned = new AtomicReference<>();
                    panel.setMentionHandler(mentioned::set);
                    tree.setSelectionPath(new TreePath(loginNode.getPath()));
                    frame.validate();
                    layoutDeep(panel);
                    DsButton mention = findButtonByAccessibleName(panel, "Mention in chat (@)");
                    assertNotNull(mention);
                    mention.doClick();
                    assertNotNull(mentioned.get());
                    assertTrue(mentioned.get().contains("Login Request"));

                    assertNotNull(findLabel(panel, "1 groups · 2 requests"));
                } finally {
                    frame.dispose();
                }
            }
        });
    }

    @Test
    void searchFiltersRowsPreservesAncestorsShowsEmptyStateAndRestoresLiveModel() throws Exception {
        onEdt(() -> {
            PlanPeekChangesTest.Fixture fixture = PlanPeekChangesTest.fixture();
            GuiPackage gui = mock(GuiPackage.class);
            when(gui.getTreeModel()).thenReturn(fixture.model());
            when(gui.getGui(any(TestElement.class))).thenReturn(mock(JMeterGUIComponent.class));
            try (var singleton = mockStatic(GuiPackage.class)) {
                singleton.when(GuiPackage::getInstance).thenReturn(gui);
                JFrame frame = new JFrame();
                PlanPeekPanel panel = new PlanPeekPanel(() -> { }, () -> { }, () -> 440);
                frame.add(panel);
                try {
                    frame.setSize(480, 760);
                    frame.setVisible(true);
                    panel.open();
                    frame.validate();
                    layoutDeep(panel);

                    JTree tree = findComponent(panel, JTree.class);
                    JTextField field = findComponent(panel, JTextField.class);
                    assertSame(fixture.model(), tree.getModel());

                    // Filter in live mode: non-matching sibling "B" must be hidden while ancestor "First Group" stays.
                    field.setText("/a");
                    frame.validate();
                    layoutDeep(panel);
                    assertTrue(tree.getModel() instanceof javax.swing.tree.DefaultTreeModel);
                    assertNotEquals(fixture.model(), tree.getModel());
                    assertTrue(containsLabelInTreeModel(tree.getModel().getRoot(), "First Group"));
                    assertFalse(containsLabelInTreeModel(tree.getModel().getRoot(), "B"));

                    // Inline highlight query is populated on StrikeLabel.
                    Object firstMatch = tree.getLastSelectedPathComponent();
                    assertNotNull(firstMatch);
                    int matchRow = tree.getRowForPath(tree.getSelectionPath());
                    Component matchRenderer = tree.getCellRenderer().getTreeCellRendererComponent(
                            tree, firstMatch, false, true, true, matchRow, false);
                    PlanPeekPanel.StrikeLabel strikeLabel = findComponent((Container) matchRenderer, PlanPeekPanel.StrikeLabel.class);
                    assertNotNull(strikeLabel);
                    assertEquals("/a", strikeLabel.highlightQuery());
                    assertEquals(Boolean.TRUE, strikeLabel.getClientProperty("html.disable"));

                    // Zero matches show empty state + Clear search button.
                    field.setText("no-such-node-xyz");
                    frame.validate();
                    layoutDeep(panel);
                    assertNotNull(findLabel(panel, "No matching elements"));
                    DsButton clearBtn = findButtonByText(panel, "Clear search");
                    clearBtn.doClick();
                    frame.validate();
                    layoutDeep(panel);
                    assertSame(fixture.model(), tree.getModel());

                    // Filtering also works cleanly over review overlay mode ("Changes").
                    panel.showChanges(fixture.preview());
                    frame.validate();
                    field.setText("/c");
                    frame.validate();
                    layoutDeep(panel);
                    assertTrue(containsLabelInTreeModel(tree.getModel().getRoot(), "C"));
                    assertFalse(containsLabelInTreeModel(tree.getModel().getRoot(), "B"));
                    field.setText("");
                    frame.validate();
                    panel.clearChanges(fixture.preview());
                    assertSame(fixture.model(), tree.getModel());
                } finally {
                    frame.dispose();
                }
            }
        });
    }

    @Test
    void verticalSplitterAdjustsDetailsHeightAndDoubleClickResets() throws Exception {
        onEdt(() -> {
            JMeterTreeModel model = new JMeterTreeModel(new TestPlan("Test Plan"));
            JMeterTreeNode root = (JMeterTreeNode) model.getRoot();
            JMeterTreeNode plan = (JMeterTreeNode) root.getChildAt(0);
            ThreadGroup tg = new ThreadGroup();
            tg.setSamplerController(new LoopController());
            JMeterTreeNode group = new JMeterTreeNode(tg, model);
            model.insertNodeInto(group, plan, plan.getChildCount());
            HTTPSamplerProxy sampler = new HTTPSamplerProxy();
            sampler.setPath("/" + "seg/".repeat(40));
            JMeterTreeNode request = new JMeterTreeNode(sampler, model);
            model.insertNodeInto(request, group, group.getChildCount());

            GuiPackage gui = mock(GuiPackage.class);
            when(gui.getTreeModel()).thenReturn(model);
            when(gui.getGui(any(TestElement.class))).thenReturn(mock(JMeterGUIComponent.class));
            try (var singleton = mockStatic(GuiPackage.class)) {
                singleton.when(GuiPackage::getInstance).thenReturn(gui);
                JFrame frame = new JFrame();
                PlanPeekPanel panel = new PlanPeekPanel(() -> { }, () -> { }, () -> 440);
                frame.add(panel);
                try {
                    frame.setSize(480, 760);
                    frame.setVisible(true);
                    panel.open();
                    JTree tree = findComponent(panel, JTree.class);
                    tree.setSelectionPath(new TreePath(request.getPath()));
                    frame.validate();
                    layoutDeep(panel);

                    PlanPeekPanel.VerticalSplitter splitter =
                            findComponent(panel, PlanPeekPanel.VerticalSplitter.class);
                    assertNotNull(splitter);
                    int initial = panel.detailsHeightForTest();
                    splitter.setDetailsHeight(320);
                    frame.validate();
                    layoutDeep(panel);
                    assertEquals(320, panel.detailsHeightForTest());

                    splitter.setDetailsHeight(20); // clamped to MIN_DETAILS_HEIGHT (96)
                    frame.validate();
                    layoutDeep(panel);
                    assertEquals(96, panel.detailsHeightForTest());

                    // Double-click resets to auto-fit.
                    java.awt.event.MouseEvent dbl = new java.awt.event.MouseEvent(
                            splitter, java.awt.event.MouseEvent.MOUSE_PRESSED, System.currentTimeMillis(),
                            java.awt.event.InputEvent.BUTTON1_DOWN_MASK, 10, 3, 2, false,
                            java.awt.event.MouseEvent.BUTTON1);
                    for (var listener : splitter.getMouseListeners()) {
                        listener.mousePressed(dbl);
                    }
                    frame.validate();
                    layoutDeep(panel);
                    assertEquals(initial, panel.detailsHeightForTest());
                } finally {
                    frame.dispose();
                }
            }
        });
    }

    @Test
    void dsCardInspectorSupportsClickableVariableLineageJumpAndBack() throws Exception {
        onEdt(() -> {
            JMeterTreeModel model = new JMeterTreeModel(new TestPlan("Test Plan"));
            JMeterTreeNode root = (JMeterTreeNode) model.getRoot();
            JMeterTreeNode plan = (JMeterTreeNode) root.getChildAt(0);
            ThreadGroup tg = new ThreadGroup();
            tg.setSamplerController(new LoopController());
            JMeterTreeNode group = new JMeterTreeNode(tg, model);
            model.insertNodeInto(group, plan, plan.getChildCount());

            CSVDataSet csv = new CSVDataSet();
            csv.setName("Users CSV");
            csv.setProperty("variableNames", "account");
            JMeterTreeNode csvNode = new JMeterTreeNode(csv, model);
            model.insertNodeInto(csvNode, group, group.getChildCount());

            HTTPSamplerProxy sampler = new HTTPSamplerProxy();
            sampler.setName("Get Account");
            sampler.setMethod("GET");
            sampler.setPath("/accounts/${account}");
            JMeterTreeNode req = new JMeterTreeNode(sampler, model);
            model.insertNodeInto(req, group, group.getChildCount());

            GuiPackage gui = mock(GuiPackage.class);
            when(gui.getTreeModel()).thenReturn(model);
            when(gui.getGui(any(TestElement.class))).thenReturn(mock(JMeterGUIComponent.class));
            try (var singleton = mockStatic(GuiPackage.class)) {
                singleton.when(GuiPackage::getInstance).thenReturn(gui);
                JFrame frame = new JFrame();
                PlanPeekPanel panel = new PlanPeekPanel(() -> { }, () -> { }, () -> 440);
                frame.add(panel);
                try {
                    frame.setSize(480, 760);
                    frame.setVisible(true);
                    panel.open();
                    JTree tree = findComponent(panel, JTree.class);
                    tree.setSelectionPath(new TreePath(req.getPath()));
                    frame.validate();
                    layoutDeep(panel);

                    assertNotNull(findLabel(panel, "GET"));
                    assertNotNull(findLabel(panel, "Request"));
                    assertNotNull(findLabel(panel, "Settings"));
                    assertNotNull(findLabel(panel, "Variables"));

                    JLabel source = findLabel(panel, "Users CSV");
                    assertNotNull(source);
                    java.awt.event.MouseEvent click = new java.awt.event.MouseEvent(
                            source, java.awt.event.MouseEvent.MOUSE_CLICKED, System.currentTimeMillis(),
                            0, 5, 5, 1, false);
                    for (var listener : source.getMouseListeners()) {
                        listener.mouseClicked(click);
                    }
                    frame.validate();
                    layoutDeep(panel);
                    assertSame(csvNode, tree.getLastSelectedPathComponent());

                    QuietButton back = findQuietButtonByAccessibleName(panel, "Back to previous element");
                    assertNotNull(back);
                    assertTrue(back.isVisible());
                    back.doClick();
                    frame.validate();
                    assertSame(req, tree.getLastSelectedPathComponent());
                } finally {
                    frame.dispose();
                }
            }
        });
    }

    @Test
    void contextMenuTogglesLiveElementAndGuardsTestPlanAndAddedRows() throws Exception {
        onEdt(() -> {
            PlanPeekChangesTest.Fixture fixture = PlanPeekChangesTest.fixture();
            GuiPackage gui = mock(GuiPackage.class);
            when(gui.getTreeModel()).thenReturn(fixture.model());
            when(gui.getGui(any(TestElement.class))).thenReturn(mock(JMeterGUIComponent.class));
            try (var singleton = mockStatic(GuiPackage.class)) {
                singleton.when(GuiPackage::getInstance).thenReturn(gui);
                JFrame frame = new JFrame();
                PlanPeekPanel panel = new PlanPeekPanel(() -> { }, () -> { }, () -> 440);
                frame.add(panel);
                try {
                    frame.setSize(480, 760);
                    frame.setVisible(true);
                    panel.open();
                    JTree tree = findComponent(panel, JTree.class);

                    // Guard TestPlan
                    TreePath planPath = new TreePath(fixture.plan().getPath());
                    tree.setSelectionPath(planPath);
                    javax.swing.JPopupMenu planMenu = panel.buildTreeContextMenu(planPath);
                    assertFalse(findMenuItem(planMenu, "Disable element").isEnabled());

                    // Toggle live sampler
                    TreePath aPath = new TreePath(fixture.a().getPath());
                    tree.setSelectionPath(aPath);
                    javax.swing.JPopupMenu aMenu = panel.buildTreeContextMenu(aPath);
                    javax.swing.JMenuItem disableItem = findMenuItem(aMenu, "Disable element");
                    assertTrue(disableItem.isEnabled());
                    disableItem.doClick();
                    assertFalse(fixture.a().isEnabled());

                    javax.swing.JPopupMenu reenableMenu = panel.buildTreeContextMenu(aPath);
                    javax.swing.JMenuItem enableItem = findMenuItem(reenableMenu, "Enable element");
                    assertTrue(enableItem.isEnabled());
                    enableItem.doClick();
                    assertTrue(fixture.a().isEnabled());

                    // Guard pending ADDED row
                    panel.showChanges(fixture.preview());
                    PlanPeekChanges.PeekRow added = rowNamed(tree.getModel().getRoot(), "C");
                    TreePath addedPath = new TreePath(added.getPath());
                    tree.setSelectionPath(addedPath);
                    javax.swing.JPopupMenu addedMenu = panel.buildTreeContextMenu(addedPath);
                    assertFalse(findMenuItem(addedMenu, "Disable element").isEnabled());
                    assertFalse(findMenuItem(addedMenu, "Edit in IDE").isEnabled());
                } finally {
                    frame.dispose();
                }
            }
        });
    }

    @Test
    void highlightAgentActivityExpandsRespectsReduceMotionAndCleansUp() throws Exception {
        onEdt(() -> {
            JMeterTreeModel model = new JMeterTreeModel(new TestPlan("Test Plan"));
            JMeterTreeNode root = (JMeterTreeNode) model.getRoot();
            JMeterTreeNode plan = (JMeterTreeNode) root.getChildAt(0);
            ThreadGroup tg = new ThreadGroup();
            tg.setSamplerController(new LoopController());
            JMeterTreeNode group = new JMeterTreeNode(tg, model);
            model.insertNodeInto(group, plan, plan.getChildCount());
            LoopController nested = new LoopController();
            nested.setName("Nested Loop");
            JMeterTreeNode nestedNode = new JMeterTreeNode(nested, model);
            model.insertNodeInto(nestedNode, group, group.getChildCount());
            HTTPSamplerProxy leaf = new HTTPSamplerProxy();
            leaf.setName("Deep Sampler");
            JMeterTreeNode leafNode = new JMeterTreeNode(leaf, model);
            model.insertNodeInto(leafNode, nestedNode, nestedNode.getChildCount());

            GuiPackage gui = mock(GuiPackage.class);
            when(gui.getTreeModel()).thenReturn(model);
            when(gui.getGui(any(TestElement.class))).thenReturn(mock(JMeterGUIComponent.class));
            try (var singleton = mockStatic(GuiPackage.class);
                 var config = mockStatic(org.qainsights.jmeter.ai.utils.AiConfig.class)) {
                singleton.when(GuiPackage::getInstance).thenReturn(gui);
                config.when(() -> org.qainsights.jmeter.ai.utils.AiConfig.getProperty(
                        MotionPreference.REDUCE_MOTION_KEY, "false")).thenReturn("false");
                JFrame frame = new JFrame();
                PlanPeekPanel panel = new PlanPeekPanel(() -> { }, () -> { }, () -> 440);
                frame.add(panel);
                try {
                    frame.setSize(480, 760);
                    frame.setVisible(true);
                    panel.open();
                    JTree tree = findComponent(panel, JTree.class);
                    tree.collapsePath(new TreePath(nestedNode.getPath()));

                    panel.highlightAgentActivity(leafNode);
                    assertSame(leafNode, panel.activeAgentNode());
                    assertTrue(tree.isExpanded(new TreePath(nestedNode.getPath())));
                    assertTrue(panel.isActivityTimerRunning());

                    config.when(() -> org.qainsights.jmeter.ai.utils.AiConfig.getProperty(
                            MotionPreference.REDUCE_MOTION_KEY, "false")).thenReturn("true");
                    panel.highlightAgentActivity(leafNode);
                    assertSame(leafNode, panel.activeAgentNode());
                    assertFalse(panel.isActivityTimerRunning());

                    panel.highlightAgentActivity(null);
                    assertTrue(panel.activeAgentNode() == null);
                    assertFalse(panel.isActivityTimerRunning());

                    panel.highlightAgentActivity(leafNode);
                    panel.unbindModel();
                    assertTrue(panel.activeAgentNode() == null);
                    assertFalse(panel.isActivityTimerRunning());
                } finally {
                    frame.dispose();
                }
            }
        });
    }

    @Test
    void fullRowDoubleClickTriggersIdeViewAndApplyFontScalesRowHeight() throws Exception {
        onEdt(() -> {
            PlanPeekChangesTest.Fixture fixture = PlanPeekChangesTest.fixture();
            GuiPackage gui = mock(GuiPackage.class);
            when(gui.getTreeModel()).thenReturn(fixture.model());
            when(gui.getGui(any(TestElement.class))).thenReturn(mock(JMeterGUIComponent.class));
            AtomicBoolean switched = new AtomicBoolean();
            try (var singleton = mockStatic(GuiPackage.class)) {
                singleton.when(GuiPackage::getInstance).thenReturn(gui);
                JFrame frame = new JFrame();
                PlanPeekPanel panel = new PlanPeekPanel(() -> { }, () -> switched.set(true), () -> 440);
                frame.add(panel);
                try {
                    frame.setSize(480, 760);
                    frame.setVisible(true);
                    panel.open();
                    frame.validate();
                    layoutDeep(panel);

                    JTree tree = findComponent(panel, JTree.class);
                    Rectangle rowBounds = tree.getPathBounds(new TreePath(fixture.a().getPath()));
                    assertNotNull(rowBounds);
                    int farRightX = Math.max(rowBounds.x + rowBounds.width + 40, tree.getWidth() - 16);
                    int midY = rowBounds.y + rowBounds.height / 2;
                    java.awt.event.MouseEvent dbl = new java.awt.event.MouseEvent(
                            tree, java.awt.event.MouseEvent.MOUSE_PRESSED, System.currentTimeMillis(),
                            java.awt.event.InputEvent.BUTTON1_DOWN_MASK, farRightX, midY, 2, false,
                            java.awt.event.MouseEvent.BUTTON1);
                    for (var listener : tree.getMouseListeners()) {
                        listener.mousePressed(dbl);
                    }
                    assertTrue(switched.get(), "double-click on right edge of row should open IDE view");

                    int baseHeight = tree.getRowHeight();
                    panel.applyFont(tree.getFont().deriveFont(22f));
                    assertTrue(tree.getRowHeight() > baseHeight, "applyFont should scale tree row height");
                } finally {
                    frame.dispose();
                }
            }
        });
    }

    @Test
    void unicodeExpandingLowercaseHighlightsPaintSafelyInDarculaAndLight() throws Exception {
        List<int[]> spans = PlanPeekPanel.findMatchSpans("İstanbul", "stanbul", 0);
        assertEquals(1, spans.size());
        assertEquals(1, spans.get(0)[0]);
        assertEquals(8, spans.get(0)[1]);

        var previousTheme = LafManager.getTheme();
        var previousLaf = UIManager.getLookAndFeel();
        try {
            for (boolean dark : new boolean[] {true, false}) {
                onEdt(() -> {
                    LafManager.install(dark ? new DarculaTheme() : new IntelliJTheme());
                    PlanPeekPanel.StrikeLabel strike = new PlanPeekPanel.StrikeLabel();
                    strike.setText("İstanbul");
                    strike.setHighlightQuery("stanbul");
                    strike.setSize(160, 24);
                    BufferedImage img = new BufferedImage(160, 24, BufferedImage.TYPE_INT_ARGB);
                    var g = img.createGraphics();
                    try {
                        strike.paint(g);
                    } finally {
                        g.dispose();
                    }

                    PlanPeekPanel.EllipsizedLabel ellipsized = new PlanPeekPanel.EllipsizedLabel();
                    ellipsized.setFullText("İstanbul");
                    ellipsized.setHighlightQuery("stanbul");
                    ellipsized.setSize(160, 24);
                    var g2 = img.createGraphics();
                    try {
                        ellipsized.paint(g2);
                    } finally {
                        g2.dispose();
                    }
                });
            }
        } finally {
            onEdt(() -> {
                LafManager.setTheme(previousTheme);
                try {
                    UIManager.setLookAndFeel(previousLaf);
                } catch (javax.swing.UnsupportedLookAndFeelException exception) {
                    throw new AssertionError(exception);
                }
            });
        }
    }

    @Test
    void clearSearchPreservesCustomNestedExpansion() throws Exception {
        onEdt(() -> {
            JMeterTreeModel model = new JMeterTreeModel(new TestPlan("Plan"));
            JMeterTreeNode root = (JMeterTreeNode) model.getRoot();
            JMeterTreeNode plan = (JMeterTreeNode) root.getChildAt(0);
            ThreadGroup tg = new ThreadGroup();
            tg.setName("Group");
            JMeterTreeNode group = new JMeterTreeNode(tg, model);
            model.insertNodeInto(group, plan, plan.getChildCount());
            org.apache.jmeter.control.TransactionController tx = new org.apache.jmeter.control.TransactionController();
            tx.setName("Checkout Tx");
            JMeterTreeNode txNode = new JMeterTreeNode(tx, model);
            model.insertNodeInto(txNode, group, group.getChildCount());
            HTTPSamplerProxy leaf = new HTTPSamplerProxy();
            leaf.setName("Pay");
            leaf.setMethod("POST");
            leaf.setPath("/pay");
            model.insertNodeInto(new JMeterTreeNode(leaf, model), txNode, txNode.getChildCount());

            GuiPackage gui = mock(GuiPackage.class);
            when(gui.getTreeModel()).thenReturn(model);
            when(gui.getGui(any(TestElement.class))).thenReturn(mock(JMeterGUIComponent.class));
            try (var singleton = mockStatic(GuiPackage.class)) {
                singleton.when(GuiPackage::getInstance).thenReturn(gui);
                JFrame frame = new JFrame();
                PlanPeekPanel panel = new PlanPeekPanel(() -> { }, () -> { }, () -> 440);
                frame.add(panel);
                try {
                    frame.setSize(440, 760);
                    frame.setVisible(true);
                    panel.open();
                    JTree tree = findComponent(panel, JTree.class);
                    TreePath txPath = new TreePath(txNode.getPath());
                    tree.expandPath(txPath);
                    assertTrue(tree.isExpanded(txPath));

                    JTextField search = findComponent(panel, JTextField.class);
                    search.setText("nonexistent-xyz-token");
                    assertEquals(0, findLabel(panel, "No matching elements") == null ? 1 : 0);

                    DsButton clearBtn = findButtonByText(panel, "Clear search");
                    clearBtn.doClick();
                    assertTrue(tree.isExpanded(txPath), "custom nested controller expansion must survive Clear search");
                } finally {
                    frame.dispose();
                }
            }
        });
    }

    @Test
    void searchInReviewModeMatchesProposedEditValues() throws Exception {
        PlanPeekChangesTest.Fixture fixture = PlanPeekChangesTest.fixture();
        PlanPeekFilter.Result result = PlanPeekFilter.build(
                fixture.preview() == null ? null : PlanPeekChanges.build(fixture.root(), fixture.preview()).getRoot(),
                fixture.root(),
                "changed",
                "changes",
                java.util.Set.of());
        assertFalse(result.matchPaths().isEmpty());
        assertTrue(containsLabelInTreeModel(result.model().getRoot(), "A"),
                "CHANGED row A should match proposed displayAfter value");
    }

    @Test
    void richElementMentionPreservesDistinctPathAndInsertsComposerPill() throws Exception {
        onEdt(() -> {
            JMeterTreeModel model = new JMeterTreeModel(new TestPlan("Plan"));
            JMeterTreeNode root = (JMeterTreeNode) model.getRoot();
            JMeterTreeNode plan = (JMeterTreeNode) root.getChildAt(0);
            ThreadGroup buyers = new ThreadGroup();
            buyers.setName("Buyers");
            JMeterTreeNode buyersNode = new JMeterTreeNode(buyers, model);
            model.insertNodeInto(buyersNode, plan, plan.getChildCount());
            HTTPSamplerProxy buyersLogin = new HTTPSamplerProxy();
            buyersLogin.setName("Login");
            JMeterTreeNode buyersLoginNode = new JMeterTreeNode(buyersLogin, model);
            model.insertNodeInto(buyersLoginNode, buyersNode, buyersNode.getChildCount());

            ThreadGroup sellers = new ThreadGroup();
            sellers.setName("Sellers");
            JMeterTreeNode sellersNode = new JMeterTreeNode(sellers, model);
            model.insertNodeInto(sellersNode, plan, plan.getChildCount());
            HTTPSamplerProxy sellersLogin = new HTTPSamplerProxy();
            sellersLogin.setName("Login");
            JMeterTreeNode sellersLoginNode = new JMeterTreeNode(sellersLogin, model);
            model.insertNodeInto(sellersLoginNode, sellersNode, sellersNode.getChildCount());

            GuiPackage gui = mock(GuiPackage.class);
            when(gui.getTreeModel()).thenReturn(model);
            when(gui.getGui(any(TestElement.class))).thenReturn(mock(JMeterGUIComponent.class));
            try (var singleton = mockStatic(GuiPackage.class)) {
                singleton.when(GuiPackage::getInstance).thenReturn(gui);
                JFrame frame = new JFrame();
                PlanPeekPanel panel = new PlanPeekPanel(() -> { }, () -> { }, () -> 440);
                frame.add(panel);
                try {
                    frame.setSize(440, 760);
                    frame.setVisible(true);
                    panel.open();
                    java.util.ArrayList<org.qainsights.jmeter.ai.intellisense.ElementMention> mentions =
                            new java.util.ArrayList<>();
                    panel.setElementMentionHandler(mentions::add);
                    JTree tree = findComponent(panel, JTree.class);
                    DsButton mentionBtn = findButtonByAccessibleName(panel, "Mention in chat (@)");

                    tree.setSelectionPath(new TreePath(buyersLoginNode.getPath()));
                    mentionBtn.doClick();
                    tree.setSelectionPath(new TreePath(sellersLoginNode.getPath()));
                    mentionBtn.doClick();

                    assertEquals(2, mentions.size());
                    assertTrue(mentions.get(0).path().contains("Buyers"));
                    assertTrue(mentions.get(1).path().contains("Sellers"));

                    org.qainsights.jmeter.ai.gui.composer.RichComposerPane composer =
                            new org.qainsights.jmeter.ai.gui.composer.RichComposerPane(3, 40);
                    composer.setText("Check");
                    composer.setCaretPosition(5);
                    composer.insertElementMentionAtCaret(mentions.get(0));
                    assertEquals(1, composer.tokenCount());
                    assertTrue(composer.serializedText().contains("Buyers"));
                } finally {
                    frame.dispose();
                }
            }
        });
    }

    @Test
    void blockCopyAndCopyAllShowTickWithoutToastAndMaskSecrets() throws Exception {
        onEdt(() -> {
            JMeterTreeModel model = new JMeterTreeModel(new TestPlan("Plan"));
            JMeterTreeNode root = (JMeterTreeNode) model.getRoot();
            JMeterTreeNode plan = (JMeterTreeNode) root.getChildAt(0);
            ThreadGroup tg = new ThreadGroup();
            tg.setName("Flow");
            JMeterTreeNode group = new JMeterTreeNode(tg, model);
            model.insertNodeInto(group, plan, plan.getChildCount());
            org.apache.jmeter.protocol.http.control.HeaderManager hm =
                    new org.apache.jmeter.protocol.http.control.HeaderManager();
            hm.setName("Auth Headers");
            hm.add(new org.apache.jmeter.protocol.http.control.Header("Authorization", "Bearer top-secret-token"));
            model.insertNodeInto(new JMeterTreeNode(hm, model), group, group.getChildCount());
            HTTPSamplerProxy post = new HTTPSamplerProxy();
            post.setName("POST Login");
            post.setMethod("POST");
            post.setPath("/login");
            JMeterTreeNode postNode = new JMeterTreeNode(post, model);
            model.insertNodeInto(postNode, group, group.getChildCount());

            GuiPackage gui = mock(GuiPackage.class);
            when(gui.getTreeModel()).thenReturn(model);
            when(gui.getGui(any(TestElement.class))).thenReturn(mock(JMeterGUIComponent.class));
            try (var singleton = mockStatic(GuiPackage.class);
                 var toast = mockStatic(org.qainsights.jmeter.ai.gui.ds.DsToast.class)) {
                singleton.when(GuiPackage::getInstance).thenReturn(gui);
                JFrame frame = new JFrame();
                PlanPeekPanel panel = new PlanPeekPanel(() -> { }, () -> { }, () -> 440);
                frame.add(panel);
                try {
                    frame.setSize(440, 760);
                    frame.setVisible(true);
                    panel.open();
                    JTree tree = findComponent(panel, JTree.class);
                    tree.setSelectionPath(new TreePath(postNode.getPath()));
                    frame.validate();
                    layoutDeep(panel);

                    CopyButton copyUrl = (CopyButton) findQuietButtonByAccessibleName(panel, "Copy URL");
                    assertNotNull(copyUrl);
                    copyUrl.doClick();
                    assertTrue(copyUrl.isCopied(), "URL copy button should switch to tick state");
                    assertEquals("/login", readClipboardText());

                    CopyButton copyHeaders = (CopyButton) findQuietButtonByAccessibleName(panel, "Copy Headers (1)");
                    assertNotNull(copyHeaders);
                    copyHeaders.doClick();
                    assertTrue(copyHeaders.isCopied(), "block copy button should switch to tick state");
                    String headersCopied = readClipboardText();
                    assertTrue(headersCopied.contains("Authorization"));
                    assertFalse(headersCopied.contains("top-secret-token"), "secrets must stay masked when copied");

                    CopyButton copyAll = (CopyButton) findQuietButtonByAccessibleName(panel, "Copy all");
                    assertNotNull(copyAll);
                    copyAll.doClick();
                    assertTrue(copyAll.isCopied(), "Copy all button should switch to tick state");
                    String allCopied = readClipboardText();
                    assertTrue(allCopied.contains("POST Login"));
                    assertTrue(allCopied.contains("Request:"));
                    assertTrue(allCopied.contains("Headers (1):"));
                    assertFalse(allCopied.contains("top-secret-token"));

                    toast.verifyNoInteractions();
                } finally {
                    frame.dispose();
                }
            }
        });
    }

    @Test
    void requestsFilterIncludesPendingAdditionSamplersAndExcludesNonSamplers() {
        PlanPeekChangesTest.Fixture fixture = PlanPeekChangesTest.fixture();
        NodeChange existingAdded = fixture.preview().changes().groups().stream()
                .flatMap(g -> g.nodes().stream())
                .filter(c -> c.kinds().contains(Kind.ADDED))
                .findFirst()
                .orElseThrow();
        var samplerId = new PlanChangeSet.NodeId(java.util.UUID.randomUUID());
        var headerId = new PlanChangeSet.NodeId(java.util.UUID.randomUUID());
        var addedSampler = new NodeChange(
                samplerId, Set.of(Kind.ADDED), "New Login", HTTPSamplerProxy.class.getName(),
                null, existingAdded.after(), List.of(), existingAdded.afterPath(), List.of(), List.of());
        var addedHeaders = new NodeChange(
                headerId, Set.of(Kind.ADDED), "New Headers",
                org.apache.jmeter.protocol.http.control.HeaderManager.class.getName(),
                null, existingAdded.after(), List.of(), existingAdded.afterPath(), List.of(), List.of());
        PlanPreview preview = new PlanPreview(
                new PlanChangeSet(List.of(new Group(
                        samplerId, List.of(addedSampler, addedHeaders), Set.of()))),
                fixture.liveNodes());
        var overlay = PlanPeekChanges.build(fixture.root(), preview);
        PlanPeekFilter.Result filtered = PlanPeekFilter.build(
                overlay.getRoot(), fixture.root(), "", "requests", java.util.Set.of());

        assertTrue(containsLabelInTreeModel(filtered.model().getRoot(), "New Login"),
                "pending HTTP sampler addition should match Requests filter");
        assertFalse(containsLabelInTreeModel(filtered.model().getRoot(), "New Headers"),
                "pending HeaderManager addition should not match Requests filter");
    }

    @Test
    void inspectorNavigationLinksAreKeyboardAccessible() throws Exception {
        onEdt(() -> {
            JMeterTreeNode root = new JMeterTreeNode(new TestPlan("Plan"), null);
            org.apache.jmeter.control.TestFragmentController fragmentElement =
                    new org.apache.jmeter.control.TestFragmentController();
            fragmentElement.setName("Shared Auth");
            JMeterTreeNode fragmentNode = new JMeterTreeNode(fragmentElement, null);
            root.add(fragmentNode);

            org.apache.jmeter.config.Arguments vars = new org.apache.jmeter.config.Arguments();
            vars.setName("Env Vars");
            vars.addArgument("token", "abc");
            JMeterTreeNode varsNode = new JMeterTreeNode(vars, null);
            root.add(varsNode);

            java.util.concurrent.atomic.AtomicReference<JMeterTreeNode> jumped =
                    new java.util.concurrent.atomic.AtomicReference<>();

            var targetEntry = new PlanPeekDetails.Entry("Target", "Shared Auth", false);
            var kvCard = new PlanPeekInspectorCards.KeyValueCard(
                    "Module",
                    List.of(targetEntry),
                    e -> fragmentNode,
                    jumped::set);
            javax.swing.JTextArea moduleLink = findTextArea(kvCard, "Shared Auth");
            assertNotNull(moduleLink);
            assertTrue(moduleLink.isFocusable(), "module link must be keyboard focusable");
            assertEquals("Jump to Shared Auth", moduleLink.getAccessibleContext().getAccessibleName());
            Object enterKey = moduleLink.getInputMap(javax.swing.JComponent.WHEN_FOCUSED)
                    .get(javax.swing.KeyStroke.getKeyStroke(java.awt.event.KeyEvent.VK_ENTER, 0));
            assertNotNull(enterKey, "module link must bind Enter");
            moduleLink.getActionMap().get(enterKey)
                    .actionPerformed(new java.awt.event.ActionEvent(moduleLink, 0, "enter"));
            assertSame(fragmentNode, jumped.get());

            jumped.set(null);
            var variablesCard = new PlanPeekInspectorCards.VariablesDetailRow();
            var varUse = new PlanPeekDetails.VariableUse("token", "Env Vars", PlanPeekDetails.Confidence.CONFIRMED);
            variablesCard.setVariables(List.of(varUse), root, root, jumped::set);
            JLabel varLink = findLabel(variablesCard, "Env Vars");
            assertNotNull(varLink);
            assertTrue(varLink.isFocusable(), "variable source link must be keyboard focusable");
            assertEquals("Jump to Env Vars", varLink.getAccessibleContext().getAccessibleName());
            Object spaceKey = varLink.getInputMap(javax.swing.JComponent.WHEN_FOCUSED)
                    .get(javax.swing.KeyStroke.getKeyStroke(java.awt.event.KeyEvent.VK_SPACE, 0));
            assertNotNull(spaceKey, "variable source link must bind Space");
            varLink.getActionMap().get(spaceKey)
                    .actionPerformed(new java.awt.event.ActionEvent(varLink, 0, "space"));
            assertSame(varsNode, jumped.get());
        });
    }

    @Test
    void footerLayoutReservesHeightWhenActionsWrapAtNarrowWidth() throws Exception {
        onEdt(() -> {
            JMeterTreeModel model = new JMeterTreeModel(new TestPlan("Plan"));
            JMeterTreeNode root = (JMeterTreeNode) model.getRoot();
            JMeterTreeNode plan = (JMeterTreeNode) root.getChildAt(0);
            ThreadGroup tg = new ThreadGroup();
            tg.setName("Users");
            tg.setSamplerController(new org.apache.jmeter.control.LoopController());
            JMeterTreeNode tgNode = new JMeterTreeNode(tg, model);
            model.insertNodeInto(tgNode, plan, 0);
            HTTPSamplerProxy sampler = new HTTPSamplerProxy();
            sampler.setName("Req");
            sampler.setPath("/${missingVar}");
            model.insertNodeInto(new JMeterTreeNode(sampler, model), tgNode, 0);

            GuiPackage gui = mock(GuiPackage.class);
            when(gui.getTreeModel()).thenReturn(model);
            when(gui.getGui(any(TestElement.class))).thenReturn(mock(JMeterGUIComponent.class));
            try (var singleton = mockStatic(GuiPackage.class)) {
                singleton.when(GuiPackage::getInstance).thenReturn(gui);
                JPanel host = new JPanel(new BorderLayout());
                PlanPeekPanel panel = new PlanPeekPanel(() -> { }, () -> { }, () -> 0);
                host.add(panel, BorderLayout.CENTER);
                JFrame frame = new JFrame();
                frame.setContentPane(host);
                frame.setSize(180, 400);
                frame.setVisible(true);
                try {
                    panel.open();
                    frame.validate();
                    layoutDeep(panel);
                    JLabel census = findLabelMatching(panel, java.util.regex.Pattern.compile("1 group"));
                    assertNotNull(census);
                    Container footer = census.getParent();
                    while (footer != null && !(footer.getLayout() != null
                            && footer.getLayout().getClass().getSimpleName().equals("FooterLayout"))) {
                        footer = footer.getParent();
                    }
                    assertNotNull(footer, "footer with FooterLayout should exist");
                    int narrowPreferredHeight = footer.getPreferredSize().height;
                    frame.setSize(520, 400);
                    frame.validate();
                    layoutDeep(panel);
                    int widePreferredHeight = footer.getPreferredSize().height;
                    assertTrue(narrowPreferredHeight > widePreferredHeight,
                            "wrapped narrow footer (" + narrowPreferredHeight
                                    + ") should reserve more height than single-row wide footer ("
                                    + widePreferredHeight + ")");
                } finally {
                    frame.dispose();
                }
            }
        });
    }

    private static String readClipboardText() {
        try {
            Object data = java.awt.Toolkit.getDefaultToolkit().getSystemClipboard()
                    .getData(java.awt.datatransfer.DataFlavor.stringFlavor);
            return data == null ? "" : data.toString();
        } catch (Exception e) {
            throw new AssertionError("Failed reading clipboard", e);
        }
    }

    private static boolean containsLabelInTreeModel(Object rootObj, String targetName) {
        java.util.Enumeration<?> rows = ((DefaultMutableTreeNode) rootObj).preorderEnumeration();
        while (rows.hasMoreElements()) {
            Object value = rows.nextElement();
            Object unwrapped = value instanceof PlanPeekFilter.FilteredRow filtered ? filtered.source : value;
            if (unwrapped instanceof PlanPeekChanges.PeekRow peekRow) {
                String name = peekRow.live != null ? peekRow.live.getName()
                        : peekRow.change != null ? peekRow.change.name() : null;
                if (targetName.equals(name)) {
                    return true;
                }
            } else if (unwrapped instanceof JMeterTreeNode node && targetName.equals(node.getName())) {
                return true;
            }
        }
        return false;
    }

    private static QuietButton findQuietButtonByAccessibleName(Container parent, String name) {
        if (parent instanceof QuietButton button
                && name.equals(button.getAccessibleContext().getAccessibleName())) {
            return button;
        }
        for (Component child : parent.getComponents()) {
            if (child instanceof Container container) {
                QuietButton found = findQuietButtonByAccessibleName(container, name);
                if (found != null) {
                    return found;
                }
            }
        }
        return null;
    }

    private static javax.swing.JMenuItem findMenuItem(javax.swing.JPopupMenu menu, String text) {
        for (Component component : menu.getComponents()) {
            if (component instanceof javax.swing.JMenuItem item && text.equals(item.getText())) {
                return item;
            }
        }
        throw new AssertionError("Menu item not found: " + text);
    }

    private static void resizeAndValidate(JFrame frame, int width, int height) {
        frame.setSize(width, height);
        frame.validate();
    }

    private static void assertPreferredSizeCallsDoNotChangeBounds(
            PlanPeekPanel panel, JScrollPane detailsScroll) {
        ArrayList<Component> components = new ArrayList<>();
        ArrayList<Rectangle> bounds = new ArrayList<>();
        rememberBounds(panel, components, bounds);
        panel.getPreferredSize();
        detailsScroll.getPreferredSize();
        detailsScroll.getViewport().getView().getPreferredSize();
        for (int i = 0; i < components.size(); i++) {
            assertEquals(bounds.get(i), components.get(i).getBounds(),
                    "preferred-size queries must not mutate component bounds");
        }
    }

    private static void rememberBounds(
            Component component, ArrayList<Component> components, ArrayList<Rectangle> bounds) {
        components.add(component);
        bounds.add(component.getBounds());
        if (component instanceof Container container) {
            for (Component child : container.getComponents()) {
                rememberBounds(child, components, bounds);
            }
        }
    }

    private static void onEdt(Runnable action) throws InvocationTargetException, InterruptedException {
        SwingUtilities.invokeAndWait(action);
    }

    private static void layoutDeep(Component component) {
        if (component instanceof Container container) {
            container.doLayout();
            for (Component child : container.getComponents()) {
                layoutDeep(child);
            }
        }
    }

    private static JLabel findLabel(Component component, String text) {
        if (component instanceof JLabel label && text.equals(label.getText())) {
            return label;
        }
        if (component instanceof Container container) {
            for (Component child : container.getComponents()) {
                JLabel found = findLabel(child, text);
                if (found != null) {
                    return found;
                }
            }
        }
        return null;
    }

    private static boolean hasLabel(Component component, String text) {
        JLabel label = findLabel(component, text);
        return label != null && label.isVisible();
    }

    private static PlanPeekChanges.PeekRow rowNamed(Object root, String name) {
        Enumeration<?> rows = ((DefaultMutableTreeNode) root).preorderEnumeration();
        while (rows.hasMoreElements()) {
            Object value = rows.nextElement();
            if (value instanceof PlanPeekChanges.PeekRow row
                    && row.change != null && name.equals(row.change.name())) {
                return row;
            }
        }
        throw new AssertionError("Preview row not found: " + name);
    }

    private static boolean containsLiveRow(Object root, JMeterTreeNode live) {
        Enumeration<?> rows = ((DefaultMutableTreeNode) root).preorderEnumeration();
        while (rows.hasMoreElements()) {
            Object value = rows.nextElement();
            if (value instanceof PlanPeekChanges.PeekRow row && row.live == live) {
                return true;
            }
        }
        return false;
    }

    private static PlanPeekChanges.PeekRow rowForLive(Object root, JMeterTreeNode live) {
        Enumeration<?> rows = ((DefaultMutableTreeNode) root).preorderEnumeration();
        while (rows.hasMoreElements()) {
            Object value = rows.nextElement();
            if (value instanceof PlanPeekChanges.PeekRow row && row.live == live) {
                return row;
            }
        }
        throw new AssertionError("Live row not found: " + live);
    }

    private static Component renderer(JTree tree, PlanPeekChanges.PeekRow row) {
        int index = tree.getRowForPath(new TreePath(row.getPath()));
        return tree.getCellRenderer().getTreeCellRendererComponent(
                tree, row, false, true, false, index, false);
    }

    private static DsButton findButtonByText(Component component, String text) {
        DsButton button = findButton(component, text);
        if (button != null) {
            return button;
        }
        throw new AssertionError("Button not found: " + text);
    }

    private static DsButton findButton(Component component, String text) {
        if (component instanceof DsButton button && text.equals(button.getText())) {
            return button;
        }
        if (component instanceof Container container) {
            for (Component child : container.getComponents()) {
                DsButton found = findButton(child, text);
                if (found != null) {
                    return found;
                }
            }
        }
        return null;
    }

    private static JLabel findLabelMatching(Component component, java.util.regex.Pattern pattern) {
        if (component instanceof JLabel label && label.getText() != null
                && pattern.matcher(label.getText()).find()) {
            return label;
        }
        if (component instanceof Container container) {
            for (Component child : container.getComponents()) {
                JLabel found = findLabelMatching(child, pattern);
                if (found != null) {
                    return found;
                }
            }
        }
        return null;
    }

    private static DsButton findButtonByAccessibleName(Container parent, String name) {
        if (parent instanceof DsButton button
                && name.equals(button.getAccessibleContext().getAccessibleName())) {
            return button;
        }
        for (Component child : parent.getComponents()) {
            if (child instanceof Container container) {
                DsButton found = findButtonByAccessibleName(container, name);
                if (found != null) {
                    return found;
                }
            }
        }
        return null;
    }

    private static boolean hasText(Component component, String text) {
        if (component instanceof JTextPane pane && pane.getText().contains(text)) {
            return true;
        }
        if (component instanceof JTextArea area && area.getText().contains(text)) {
            return true;
        }
        if (component instanceof Container container) {
            for (Component child : container.getComponents()) {
                if (hasText(child, text)) {
                    return true;
                }
            }
        }
        return false;
    }

    private static JTextPane findTextPaneContaining(Component component, String text) {
        if (component instanceof JTextPane pane && pane.getText().contains(text)) {
            return pane;
        }
        if (component instanceof Container container) {
            for (Component child : container.getComponents()) {
                JTextPane found = findTextPaneContaining(child, text);
                if (found != null) {
                    return found;
                }
            }
        }
        return null;
    }

    private static JTextArea findTextArea(Component component, String text) {
        if (component instanceof JTextArea textArea && text.equals(textArea.getText())) {
            return textArea;
        }
        if (component instanceof Container container) {
            for (Component child : container.getComponents()) {
                JTextArea found = findTextArea(child, text);
                if (found != null) {
                    return found;
                }
            }
        }
        return null;
    }

    private static <T extends Component> T findComponent(Container parent, Class<T> type) {
        if (type.isInstance(parent)) {
            return type.cast(parent);
        }
        for (Component child : parent.getComponents()) {
            if (type.isInstance(child)) {
                return type.cast(child);
            }
            if (child instanceof Container container) {
                T found = findComponent(container, type);
                if (found != null) {
                    return found;
                }
            }
        }
        return null;
    }

    private static JScrollPane findDetailsScrollPane(Container parent) {
        if (parent instanceof JScrollPane scrollPane
                && scrollPane.getViewport().getView() instanceof JPanel) {
            return scrollPane;
        }
        for (Component child : parent.getComponents()) {
            if (child instanceof Container container) {
                JScrollPane found = findDetailsScrollPane(container);
                if (found != null) {
                    return found;
                }
            }
        }
        return null;
    }

    private static JScrollPane findTreeScrollPane(Container parent) {
        if (parent instanceof JScrollPane scrollPane
                && scrollPane.getViewport().getView() instanceof JTree) {
            return scrollPane;
        }
        for (Component child : parent.getComponents()) {
            if (child instanceof Container container) {
                JScrollPane found = findTreeScrollPane(container);
                if (found != null) {
                    return found;
                }
            }
        }
        return null;
    }
}
