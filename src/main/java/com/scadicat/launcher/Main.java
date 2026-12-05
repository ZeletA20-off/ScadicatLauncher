package com.scadicat.launcher;

import javax.swing.*;
import java.awt.*;
import java.awt.Dialog;
import java.awt.event.ComponentAdapter;
import java.awt.event.ComponentEvent;
import java.io.InputStream;
import javax.imageio.ImageIO;
import java.util.prefs.Preferences;
import java.io.File;
import java.io.IOException;

public class Main extends JFrame {

    private Image backgroundImage;
    private final Color accentColor = new Color(0x4A5BE8);
    private ButtonGroup versionGroup;
    private JLabel verLabel;
    private RoundButton playBtn;
    private RoundButton updateBtn;
    private final Preferences prefs = Preferences.userNodeForPackage(Main.class);
    private static File getGameDirectory() {
        String os = System.getProperty("os.name", "").toLowerCase();
        return os.contains("win")
                ? new File("C:\\scadicat")
                : new File(System.getProperty("user.home"), "Scadicat");
    }
    private JTextField nickField;
    private double uiScale = 1.0;

    private JProgressBar progressBar;
    private JPanel progressPanel;

    public Main() {
        setTitle("Scadicat");
        setSize(1000, 600);
        setLocationRelativeTo(null);
        setDefaultCloseOperation(JFrame.EXIT_ON_CLOSE);

        try {
            InputStream is = getClass().getResourceAsStream("/background.png");
            if (is != null) backgroundImage = ImageIO.read(is);
        } catch (Exception e) { e.printStackTrace(); }

        JPanel mainPanel = new JPanel(new BorderLayout()) {
            @Override
            protected void paintComponent(Graphics g) {
                super.paintComponent(g);
                if (backgroundImage != null) g.drawImage(backgroundImage, 0, 0, getWidth(), getHeight(), this);
                else { g.setColor(accentColor); g.fillRect(0, 0, getWidth(), getHeight()); }
            }
        };
        mainPanel.setOpaque(false);
        mainPanel.add(createContentPanel(), BorderLayout.CENTER);

        JPanel southWrapper = new JPanel(new BorderLayout());
        southWrapper.setOpaque(false);

        createProgressBar();
        southWrapper.add(progressPanel, BorderLayout.NORTH);

        southWrapper.add(createBottomPanel(), BorderLayout.CENTER);

        mainPanel.add(southWrapper, BorderLayout.SOUTH);
        setContentPane(mainPanel);
        addComponentListener(new ComponentAdapter() {
            @Override public void componentResized(ComponentEvent e) {
                applyUiScale();
            }
        });
        applyUiScale();
    }

    private void applyUiScale() {
        double next = Math.max(1.0, Math.min(1.8, Math.min(getWidth() / 1000.0, getHeight() / 600.0)));
        if (Math.abs(next - uiScale) < 0.04) return;
        uiScale = next;
        scaleButtons(getContentPane());
        revalidate();
        repaint();
    }

    private void scaleButtons(Container parent) {
        for (Component component : parent.getComponents()) {
            if (component instanceof RoundButton button) {
                String text = button.getText();
                if (text == null || text.isEmpty()) {
                    button.setPreferredSize(new Dimension((int)(60 * uiScale), (int)(60 * uiScale)));
                } else if ("ИГРАТЬ".equals(text) || "...".equals(text)) {
                    button.setPreferredSize(new Dimension((int)(100 * uiScale), (int)(40 * uiScale)));
                    button.setFont(new Font("Comic Sans MS", Font.BOLD, Math.max(16, (int)(16 * uiScale))));
                }
            } else if (component instanceof VersionButton button) {
                button.setPreferredSize(new Dimension((int)(180 * uiScale), (int)(42 * uiScale)));
                button.setFont(new Font("Comic Sans MS", Font.BOLD, Math.max(14, (int)(14 * uiScale))));
            }
            if (component instanceof Container child) scaleButtons(child);
        }
    }

    private void createProgressBar() {
        progressBar = new JProgressBar(0, 100) {
            @Override
            protected void paintComponent(Graphics g) {
                Graphics2D g2 = (Graphics2D) g.create();
                g2.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);

                g2.setColor(new Color(0, 0, 0, 150));
                g2.fillRoundRect(0, 0, getWidth(), getHeight(), 10, 10);

                int filledWidth = (int) ((getWidth() * (getValue() - getMinimum())) / (double) (getMaximum() - getMinimum()));
                if (filledWidth > 0) {
                    g2.setColor(accentColor);
                    g2.fillRoundRect(0, 0, filledWidth, getHeight(), 10, 10);
                }

                g2.setColor(Color.WHITE);
                g2.setFont(new Font("Comic Sans MS", Font.BOLD, 12));
                String text = getValue() + "%";
                FontMetrics fm = g2.getFontMetrics();
                int x = (getWidth() - fm.stringWidth(text)) / 2;
                int y = (fm.getAscent() + (getHeight() - (fm.getAscent() + fm.getDescent())) / 2);
                g2.drawString(text, x, y);
                g2.dispose();
            }
        };
        progressBar.setPreferredSize(new Dimension(400, 20));
        progressBar.setBorderPainted(false);

        progressPanel = new JPanel(new FlowLayout(FlowLayout.CENTER, 0, 5));
        progressPanel.setOpaque(false);
        progressPanel.add(progressBar);
        progressPanel.setVisible(false);
    }

    private JPanel createContentPanel() {
        JPanel content = new JPanel(new BorderLayout());
        content.setOpaque(false);
        JPanel rightPanel = new JPanel(new BorderLayout());
        rightPanel.setOpaque(false);
        rightPanel.setBorder(BorderFactory.createEmptyBorder(20, 20, 20, 20));

        RoundPanel versionPanel = new RoundPanel(20, new Color(0, 0, 0, 150), accentColor);
        versionPanel.setLayout(new BorderLayout());
        versionPanel.setPreferredSize(new Dimension(200, 300));

        JLabel versionTitle = new JLabel("Версии", SwingConstants.CENTER);
        versionTitle.setForeground(Color.WHITE);
        versionTitle.setFont(new Font("Comic Sans MS", Font.BOLD, 18));
        versionTitle.setBorder(BorderFactory.createMatteBorder(0, 0, 2, 0, accentColor));

        JPanel versionsList = new JPanel();
        versionsList.setOpaque(false);
        versionsList.setLayout(new BoxLayout(versionsList, BoxLayout.Y_AXIS));
        versionsList.setBorder(BorderFactory.createEmptyBorder(10, 10, 10, 10));

        versionGroup = new ButtonGroup();
        addVersionButton(versionsList, "1.21.1 NeoForge", true);

        versionPanel.add(versionTitle, BorderLayout.NORTH);
        versionPanel.add(versionsList, BorderLayout.CENTER);
        rightPanel.add(versionPanel, BorderLayout.CENTER);
        content.add(rightPanel, BorderLayout.EAST);
        return content;
    }

    private void addVersionButton(JPanel parent, String text, boolean selected) {
        VersionButton btn = new VersionButton(text);
        btn.setPreferredSize(new Dimension(180, 42));
        btn.setSelected(selected);
        versionGroup.add(btn);
        parent.add(btn);
        parent.add(Box.createRigidArea(new Dimension(0, 10)));
        btn.addActionListener(e -> { if (verLabel != null) verLabel.setText(text); });
    }

    private JPanel createBottomPanel() {
        JPanel bottomPanel = new JPanel(new GridBagLayout());
        bottomPanel.setOpaque(false);
        bottomPanel.setBorder(BorderFactory.createMatteBorder(2, 0, 0, 0, accentColor));

        GridBagConstraints gbc = new GridBagConstraints();
        gbc.fill = GridBagConstraints.BOTH;
        gbc.insets = new Insets(10, 10, 10, 10);
        gbc.weighty = 1.0;

        JPanel leftBtnsPanel = new JPanel(new FlowLayout(FlowLayout.LEFT, 10, 0));
        leftBtnsPanel.setOpaque(false);

        RoundButton settingsBtn = new RoundButton("", 15, new Color(0, 0, 0, 150), accentColor);
        settingsBtn.setPreferredSize(new Dimension(60, 60));
        settingsBtn.setIcon(new Icon() {
            @Override public void paintIcon(Component c, Graphics g, int x, int y) {
                Graphics2D g2 = (Graphics2D) g.create();
                g2.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
                g2.setColor(Color.WHITE);
                g2.setStroke(new BasicStroke(3, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
                int cx = x + 30, cy = y + 30;
                g2.drawLine(cx - 8, cy + 8, cx + 8, cy - 8);
                g2.drawOval(cx + 4, cy - 12, 8, 8);
                g2.drawOval(cx - 12, cy + 4, 8, 8);
                g2.dispose();
            }
            @Override public int getIconWidth() { return 60; }
            @Override public int getIconHeight() { return 60; }
        });
        settingsBtn.setHorizontalTextPosition(SwingConstants.CENTER);
        settingsBtn.setVerticalTextPosition(SwingConstants.CENTER);
        settingsBtn.addActionListener(e -> showSettings());
        leftBtnsPanel.add(settingsBtn);

        updateBtn = new RoundButton("", 15, new Color(0, 0, 0, 150), accentColor);
        updateBtn.setPreferredSize(new Dimension(60, 60));
        updateBtn.setIcon(new Icon() {
            @Override public void paintIcon(Component c, Graphics g, int x, int y) {
                Graphics2D g2 = (Graphics2D) g.create();
                g2.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
                g2.setColor(Color.WHITE);
                g2.setStroke(new BasicStroke(3, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
                int cx = x + 30, cy = y + 30;
                g2.drawArc(cx - 12, cy - 12, 24, 24, 45, 180);
                g2.drawArc(cx - 12, cy - 12, 24, 24, 225, 180);
                g2.drawLine(cx + 8, cy - 10, cx + 12, cy - 5);
                g2.drawLine(cx + 8, cy - 10, cx + 3, cy - 8);
                g2.drawLine(cx - 8, cy + 10, cx - 12, cy + 5);
                g2.drawLine(cx - 8, cy + 10, cx - 3, cy + 8);
                g2.dispose();
            }
            @Override public int getIconWidth() { return 60; }
            @Override public int getIconHeight() { return 60; }
        });
        updateBtn.setHorizontalTextPosition(SwingConstants.CENTER);
        updateBtn.setVerticalTextPosition(SwingConstants.CENTER);
        updateBtn.addActionListener(e -> runInstaller(false));

        leftBtnsPanel.add(updateBtn);
        gbc.weightx = 0;
        bottomPanel.add(leftBtnsPanel, gbc);

        RoundPanel midPanel = new RoundPanel(15, new Color(0, 0, 0, 150), accentColor);
        midPanel.setLayout(new BorderLayout());
        midPanel.setPreferredSize(new Dimension(400, 60));

        verLabel = new JLabel("1.21.1 NeoForge");
        verLabel.setForeground(Color.WHITE);
        verLabel.setFont(new Font("Comic Sans MS", Font.BOLD, 16));
        verLabel.setBorder(BorderFactory.createEmptyBorder(0, 15, 0, 0));
        midPanel.add(verLabel, BorderLayout.WEST);

        playBtn = new RoundButton("ИГРАТЬ", 10, accentColor, Color.WHITE);
        playBtn.setFont(new Font("Comic Sans MS", Font.BOLD, 16));
        playBtn.setPreferredSize(new Dimension(100, 40));
        playBtn.addActionListener(e -> runInstaller(true));

        JPanel playWrapper = new JPanel(new GridBagLayout());
        playWrapper.setOpaque(false);
        playWrapper.setBorder(BorderFactory.createEmptyBorder(0, 0, 0, 15));
        playWrapper.add(playBtn);
        midPanel.add(playWrapper, BorderLayout.EAST);

        gbc.weightx = 1.0;
        bottomPanel.add(midPanel, gbc);

        RoundPanel nickPanel = new RoundPanel(15, new Color(0, 0, 0, 150), accentColor);
        nickPanel.setLayout(new BorderLayout());
        nickPanel.setBorder(BorderFactory.createEmptyBorder(5, 15, 5, 15));
        nickPanel.setPreferredSize(new Dimension(180, 60));

        JLabel nickLabel = new JLabel("Ник:");
        nickLabel.setForeground(Color.WHITE);
        nickLabel.setFont(new Font("Comic Sans MS", Font.BOLD, 14));

        nickField = new JTextField(prefs.get("nickname", "player"));
        nickField.setForeground(Color.WHITE);
        nickField.setCaretColor(Color.WHITE);
        nickField.setFont(new Font("Comic Sans MS", Font.PLAIN, 18));
        nickField.setBorder(null);
        nickField.setOpaque(false);

        nickPanel.add(nickLabel, BorderLayout.NORTH);
        nickPanel.add(nickField, BorderLayout.CENTER);

        gbc.weightx = 0;
        bottomPanel.add(nickPanel, gbc);

        return bottomPanel;
    }

    private void showSettings() {
        JDialog dialog = new JDialog(this, "Настройки Scadicat", true);
        dialog.setSize(600, 620);
        dialog.setLocationRelativeTo(this);
        dialog.setResizable(false);

        Color dark = new Color(18, 20, 34, 245);
        Color card = new Color(0, 0, 0, 145);
        JPanel root = new JPanel(new BorderLayout(12, 12)) {
            @Override protected void paintComponent(Graphics g) {
                Graphics2D g2 = (Graphics2D) g.create();
                g2.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
                g2.setColor(dark); g2.fillRoundRect(0, 0, getWidth(), getHeight(), 22, 22);
                g2.dispose();
            }
        };
        root.setOpaque(false);
        root.setBorder(BorderFactory.createEmptyBorder(18, 20, 18, 20));

        JLabel title = new JLabel("НАСТРОЙКИ", SwingConstants.LEFT);
        title.setFont(new Font("Comic Sans MS", Font.BOLD, 22));
        title.setForeground(Color.WHITE);
        title.setBorder(BorderFactory.createMatteBorder(0, 0, 2, 0, accentColor));
        root.add(title, BorderLayout.NORTH);

        JPanel fields = new JPanel();
        fields.setOpaque(false);
        fields.setLayout(new BoxLayout(fields, BoxLayout.Y_AXIS));

        JComboBox<String> ramBox = new JComboBox<>(new String[]{"2G", "3G", "4G", "5G", "6G", "8G", "10G", "12G"});
        ramBox.setSelectedItem(prefs.get("ram", "8G"));
        styleCombo(ramBox);
        addSettingsRow(fields, "Оперативная память", ramBox, card);

        JTextField javaField = new JTextField(prefs.get("javaPath", ""));
        styleTextField(javaField);
        RoundButton browse = new RoundButton("ОБЗОР", 10, accentColor, accentColor);
        browse.setPreferredSize(new Dimension(95, 38));
        browse.addActionListener(ev -> {
            JFileChooser chooser = new JFileChooser(); chooser.setFileSelectionMode(JFileChooser.FILES_ONLY);
            chooser.setFileFilter(new javax.swing.filechooser.FileNameExtensionFilter("Java executable", "exe"));
            if (chooser.showOpenDialog(dialog) == JFileChooser.APPROVE_OPTION) javaField.setText(chooser.getSelectedFile().getAbsolutePath());
        });
        JPanel javaRow = new JPanel(new BorderLayout(8, 0)); javaRow.setOpaque(false);
        javaRow.add(javaField, BorderLayout.CENTER); javaRow.add(browse, BorderLayout.EAST);
        addSettingsRow(fields, "Путь к Java (пусто — Java лаунчера)", javaRow, card);

        RoundButton logsButton = new RoundButton("ПОСМОТРЕТЬ ЛОГИ", 10, accentColor, accentColor);
        logsButton.setPreferredSize(new Dimension(220, 40));
        logsButton.setAlignmentX(Component.LEFT_ALIGNMENT);
        logsButton.addActionListener(ev -> showLogsDialog(dialog));
        addSettingsRow(fields, "Журнал запуска, загрузки модов и ошибок", logsButton, card);

        JLabel hint = new JLabel("Изменения сохраняются при нажатии СОХРАНИТЬ");
        hint.setForeground(new Color(190, 195, 215)); hint.setFont(new Font("Comic Sans MS", Font.PLAIN, 12));
        hint.setBorder(BorderFactory.createEmptyBorder(4, 5, 10, 5)); fields.add(hint);
        root.add(fields, BorderLayout.CENTER);

        JPanel actions = new JPanel(new GridLayout(1, 2, 10, 0)); actions.setOpaque(false);
        RoundButton open = new RoundButton("ОТКРЫТЬ ПАПКУ", 12, card, accentColor);
        RoundButton remove = new RoundButton("УДАЛИТЬ NEOFORGE", 12, new Color(125, 35, 50), new Color(220, 70, 90));
        open.addActionListener(ev -> { try { File gameFolder = getGameDirectory(); if (!gameFolder.exists() && !gameFolder.mkdirs()) throw new IOException("Не удалось создать папку: " + gameFolder); Desktop.getDesktop().open(gameFolder); } catch (Exception ex) { JOptionPane.showMessageDialog(dialog, ex.getMessage(), "Ошибка", JOptionPane.ERROR_MESSAGE); } });
        remove.addActionListener(ev -> removeNeoForge());
        actions.add(open); actions.add(remove);

        JPanel bottom = new JPanel(new BorderLayout(0, 10)); bottom.setOpaque(false);
        bottom.add(actions, BorderLayout.NORTH);
        JPanel buttons = new JPanel(new FlowLayout(FlowLayout.RIGHT, 8, 0)); buttons.setOpaque(false);
        RoundButton cancel = new RoundButton("ОТМЕНА", 10, card, accentColor);
        RoundButton save = new RoundButton("СОХРАНИТЬ", 10, accentColor, accentColor);
        cancel.setPreferredSize(new Dimension(120, 40)); save.setPreferredSize(new Dimension(140, 40));
        cancel.addActionListener(ev -> dialog.dispose());
        save.addActionListener(ev -> {
            prefs.put("ram", (String) ramBox.getSelectedItem()); prefs.put("javaPath", javaField.getText().trim());
            prefs.put("nickname", nickField.getText().trim().isEmpty() ? "player" : nickField.getText().trim());
            try { prefs.flush(); } catch (Exception ignored) {}
            dialog.dispose();
        });
        buttons.add(cancel); buttons.add(save); bottom.add(buttons, BorderLayout.SOUTH);
        root.add(bottom, BorderLayout.SOUTH);
        dialog.setContentPane(root); dialog.setVisible(true);
    }

    private void showLogsDialog(Window owner) {
        JDialog logsDialog = new JDialog(owner, "Журнал Scadicat", Dialog.ModalityType.APPLICATION_MODAL);
        logsDialog.setSize(900, 600);
        logsDialog.setMinimumSize(new Dimension(700, 420));
        logsDialog.setLocationRelativeTo(owner);

        JPanel panel = new JPanel(new BorderLayout(10, 10));
        panel.setBackground(new Color(18, 20, 34));
        panel.setBorder(BorderFactory.createEmptyBorder(12, 12, 12, 12));

        JLabel fileLabel = new JLabel("Файл: " + LauncherLog.getLogFile());
        fileLabel.setForeground(Color.WHITE);
        fileLabel.setFont(new Font("Comic Sans MS", Font.PLAIN, 12));
        panel.add(fileLabel, BorderLayout.NORTH);

        JTextArea logArea = new JTextArea();
        logArea.setEditable(false);
        logArea.setLineWrap(false);
        logArea.setWrapStyleWord(false);
        logArea.setFont(new Font(Font.MONOSPACED, Font.PLAIN, 12));
        logArea.setForeground(new Color(225, 230, 245));
        logArea.setBackground(new Color(10, 12, 20));
        logArea.setCaretColor(Color.WHITE);
        logArea.setBorder(BorderFactory.createEmptyBorder(8, 8, 8, 8));

        JScrollPane scroll = new JScrollPane(logArea);
        scroll.getViewport().setBackground(new Color(10, 12, 20));
        panel.add(scroll, BorderLayout.CENTER);

        RoundButton refresh = new RoundButton("ОБНОВИТЬ", 10, new Color(40, 45, 70), accentColor);
        RoundButton openFile = new RoundButton("ОТКРЫТЬ ФАЙЛ", 10, new Color(40, 45, 70), accentColor);
        RoundButton close = new RoundButton("ЗАКРЫТЬ", 10, accentColor, accentColor);

        refresh.addActionListener(ev -> refreshLogViewer(logArea));
        openFile.addActionListener(ev -> {
            try {
                File log = LauncherLog.getLogFile().toFile();
                if (!log.exists()) throw new IOException("Файл журнала пока не создан.");
                if (!Desktop.isDesktopSupported()) throw new IOException("Открытие файлов не поддерживается в этой системе.");
                Desktop.getDesktop().open(log);
            } catch (Exception ex) {
                JOptionPane.showMessageDialog(logsDialog, ex.getMessage(), "Не удалось открыть журнал",
                        JOptionPane.ERROR_MESSAGE);
            }
        });
        close.addActionListener(ev -> logsDialog.dispose());

        JPanel actions = new JPanel(new FlowLayout(FlowLayout.RIGHT, 8, 0));
        actions.setOpaque(false);
        actions.add(refresh);
        actions.add(openFile);
        actions.add(close);
        panel.add(actions, BorderLayout.SOUTH);

        refreshLogViewer(logArea);
        javax.swing.Timer liveRefresh = new javax.swing.Timer(750, ev -> refreshLogViewer(logArea));
        liveRefresh.start();
        logsDialog.addWindowListener(new java.awt.event.WindowAdapter() {
            @Override public void windowClosed(java.awt.event.WindowEvent ev) {
                liveRefresh.stop();
            }
            @Override public void windowClosing(java.awt.event.WindowEvent ev) {
                liveRefresh.stop();
            }
        });

        logsDialog.setContentPane(panel);
        logsDialog.setVisible(true);
        liveRefresh.stop();
    }

    private void refreshLogViewer(JTextArea logArea) {
        String latest = LauncherLog.readRecentText(1024 * 1024);
        String current = logArea.getText();
        if (latest.equals(current)) return;

        int previousCaret = logArea.getCaretPosition();
        boolean followTail = previousCaret >= Math.max(0, logArea.getDocument().getLength() - 3);
        logArea.setText(latest);
        if (followTail) {
            logArea.setCaretPosition(logArea.getDocument().getLength());
        } else {
            logArea.setCaretPosition(Math.min(previousCaret, logArea.getDocument().getLength()));
        }
    }

    private void addSettingsRow(JPanel parent, String labelText, JComponent control, Color cardColor) {
        RoundPanel card = new RoundPanel(15, cardColor, accentColor);
        card.setLayout(new BorderLayout(10, 8)); card.setBorder(BorderFactory.createEmptyBorder(12, 14, 12, 14));
        JLabel label = new JLabel(labelText); label.setForeground(Color.WHITE); label.setFont(new Font("Comic Sans MS", Font.BOLD, 14));
        card.add(label, BorderLayout.NORTH); card.add(control, BorderLayout.CENTER);
        card.setAlignmentX(Component.LEFT_ALIGNMENT); card.setMaximumSize(new Dimension(Integer.MAX_VALUE, 100));
        parent.add(card); parent.add(Box.createRigidArea(new Dimension(0, 12)));
    }

    private void styleTextField(JTextField field) {
        field.setForeground(Color.WHITE); field.setCaretColor(Color.WHITE); field.setFont(new Font("Comic Sans MS", Font.PLAIN, 14));
        field.setBackground(new Color(30, 32, 48)); field.setBorder(BorderFactory.createCompoundBorder(BorderFactory.createLineBorder(accentColor, 1), BorderFactory.createEmptyBorder(8, 8, 8, 8)));
    }

    private void styleCombo(JComboBox<String> combo) {
        combo.setForeground(Color.WHITE); combo.setBackground(new Color(30, 32, 48)); combo.setFont(new Font("Comic Sans MS", Font.BOLD, 14));
    }

    private void removeNeoForge() {
        if (JOptionPane.showConfirmDialog(this, "Удалить папки версий NeoForge? Миры и папка mods останутся.", "Подтверждение", JOptionPane.YES_NO_OPTION) != JOptionPane.YES_OPTION) return;
        try {
            File versions = new File(getGameDirectory(), "versions");
            if (versions.isDirectory()) for (File f : versions.listFiles()) if (f.isDirectory() && f.getName().toLowerCase().contains("neoforge")) deleteTree(f);
            JOptionPane.showMessageDialog(this, "Папки NeoForge удалены. Миры и моды не затронуты.");
        } catch (Exception ex) { JOptionPane.showMessageDialog(this, "Ошибка удаления: " + ex.getMessage()); }
    }
    private void deleteTree(File f) throws Exception { if (f.isDirectory()) { File[] c=f.listFiles(); if(c!=null) for(File x:c) deleteTree(x); } if(!f.delete()) throw new IOException("Не удалось удалить: "+f); }

    private void runInstaller(boolean isPlay) {
        if (nickField != null) prefs.put("nickname", nickField.getText().trim().isEmpty() ? "player" : nickField.getText().trim());
        playBtn.setEnabled(false);
        updateBtn.setEnabled(false);
        playBtn.setText("...");

        progressPanel.setVisible(true);
        progressBar.setValue(0);
        revalidate();
        repaint();

        new Thread(() -> {
            try {
                Starter.start(verLabel.getText(), prefs.get("nickname", "player"), !isPlay, isPlay, percent -> {
                    SwingUtilities.invokeLater(() -> progressBar.setValue(percent));
                });

                SwingUtilities.invokeLater(() -> {
                    if (!isPlay) {
                        JOptionPane.showMessageDialog(Main.this, "Обновление завершено!", "Успех", JOptionPane.INFORMATION_MESSAGE);
                    }
                    resetUI();
                });
            } catch (Exception ex) {
                System.err.println("Ошибка выполнения операции лаунчера: " + ex.getMessage());
                ex.printStackTrace(System.err);
                SwingUtilities.invokeLater(() -> {
                    JOptionPane.showMessageDialog(Main.this, "Ошибка: " + ex.getMessage(), "Ошибка", JOptionPane.ERROR_MESSAGE);
                    resetUI();
                });
            }
        }).start();
    }

    private void resetUI() {
        playBtn.setText("ИГРАТЬ");
        playBtn.setEnabled(true);
        updateBtn.setEnabled(true);
        progressPanel.setVisible(false);
        revalidate();
        repaint();
    }

    class RoundPanel extends JPanel {
        private final int radius; private final Color bgColor; private final Color borderColor;
        public RoundPanel(int radius, Color bgColor, Color borderColor) {
            this.radius = radius; this.bgColor = bgColor; this.borderColor = borderColor; setOpaque(false);
        }
        @Override protected void paintComponent(Graphics g) {
            super.paintComponent(g); Graphics2D g2 = (Graphics2D) g.create();
            g2.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
            g2.setColor(bgColor); g2.fillRoundRect(0, 0, getWidth() - 1, getHeight() - 1, radius, radius);
            g2.setColor(borderColor); g2.setStroke(new BasicStroke(2)); g2.drawRoundRect(0, 0, getWidth() - 2, getHeight() - 2, radius, radius);
            g2.dispose();
        }
    }

    class RoundButton extends JButton {
        private final int radius; private final Color bgColor; private final Color borderColor;
        public RoundButton(String text, int radius, Color bgColor, Color borderColor) {
            super(text); this.radius = radius; this.bgColor = bgColor; this.borderColor = borderColor;
            setForeground(Color.WHITE); setContentAreaFilled(false); setFocusPainted(false); setBorderPainted(false); setCursor(new Cursor(Cursor.HAND_CURSOR));
        }
        @Override protected void paintComponent(Graphics g) {
            Graphics2D g2 = (Graphics2D) g.create(); g2.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
            if (!isEnabled()) g2.setColor(bgColor.darker().darker());
            else if (getModel().isPressed()) g2.setColor(bgColor.darker());
            else g2.setColor(bgColor);
            g2.fillRoundRect(0, 0, getWidth(), getHeight(), radius, radius);
            g2.setColor(borderColor); g2.setStroke(new BasicStroke(2)); g2.drawRoundRect(0, 0, getWidth() - 1, getHeight() - 1, radius, radius);
            g2.dispose(); super.paintComponent(g);
        }
    }

    class VersionButton extends JToggleButton {
        public VersionButton(String text) {
            super(text); setFont(new Font("Comic Sans MS", Font.BOLD, 14)); setForeground(Color.WHITE);
            setContentAreaFilled(false); setFocusPainted(false); setBorderPainted(false); setCursor(new Cursor(Cursor.HAND_CURSOR));
        }
        @Override protected void paintComponent(Graphics g) {
            Graphics2D g2 = (Graphics2D) g.create(); g2.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
            if (isSelected()) g2.setColor(accentColor); else g2.setColor(new Color(255, 255, 255, 30));
            g2.fillRoundRect(0, 0, getWidth(), getHeight(), 10, 10);
            g2.setColor(isSelected() ? Color.WHITE : new Color(255, 255, 255, 100));
            g2.setStroke(new BasicStroke(1)); g2.drawRoundRect(0, 0, getWidth() - 1, getHeight() - 1, 10, 10);
            g2.dispose(); super.paintComponent(g);
        }
    }

    public static void main(String[] args) {
        LauncherLog.initialize();
        System.out.println("Инициализация интерфейса Scadicat...");
        try {
            UIManager.setLookAndFeel(UIManager.getSystemLookAndFeelClassName());
        } catch (Exception ex) {
            System.err.println("Не удалось установить системную тему: " + ex.getMessage());
            ex.printStackTrace(System.err);
        }
        SwingUtilities.invokeLater(() -> {
            try {
                new Main().setVisible(true);
                System.out.println("Окно Scadicat открыто.");
            } catch (Throwable error) {
                System.err.println("Не удалось создать окно Scadicat: " + error);
                error.printStackTrace(System.err);
                throw error;
            }
        });
    }
}