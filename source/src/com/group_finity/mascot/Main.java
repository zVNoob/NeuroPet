package com.group_finity.mascot;

import com.formdev.flatlaf.FlatDarkLaf;
import com.formdev.flatlaf.FlatLaf;
import com.formdev.flatlaf.FlatLightLaf;
import com.formdev.flatlaf.themes.FlatMacDarkLaf;
import com.formdev.flatlaf.themes.FlatMacLightLaf;
import com.group_finity.mascot.behavior.BehaviorExecutionException;
import com.group_finity.mascot.behavior.UserBehavior;
import com.group_finity.mascot.config.BehaviorInstantiationException;
import com.group_finity.mascot.config.Configuration;
import com.group_finity.mascot.config.ConfigurationException;
import com.group_finity.mascot.config.Entry;
import com.group_finity.mascot.image.Filter;
import com.group_finity.mascot.image.ImagePairs;
import com.group_finity.mascot.image.ImageUtils;
import com.group_finity.mascot.imagesetchooser.ImageSetChooser;
import com.group_finity.mascot.platform.NativeFactory;
import com.group_finity.mascot.sound.Sounds;
import com.jthemedetecor.OsThemeDetector;
import org.apache.commons.exec.OS;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.w3c.dom.Document;
import org.w3c.dom.NodeList;
import org.xml.sax.SAXException;
import org.xml.sax.SAXParseException;

import javax.imageio.ImageIO;
import javax.swing.*;
import javax.swing.border.EmptyBorder;
import javax.swing.event.PopupMenuEvent;
import javax.swing.event.PopupMenuListener;
import javax.xml.parsers.DocumentBuilder;
import javax.xml.parsers.DocumentBuilderFactory;
import javax.xml.parsers.ParserConfigurationException;
import java.awt.*;
import java.awt.event.MouseEvent;
import java.awt.event.MouseListener;
import java.awt.image.BufferedImage;
import java.io.File;
import java.io.FileNotFoundException;
import java.io.IOException;
import java.io.InputStream;
import java.lang.reflect.InvocationTargetException;
import java.net.URL;
import java.net.URLClassLoader;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.*;
import java.util.List;
import java.util.concurrent.ConcurrentHashMap;
import java.util.logging.LogManager;

/**
 * Program entry point for NeuroPet on the Shimeji-Desktop JDK 25 engine.
 *
 * @author Yuki Yamada
 * @author Shimeji-ee Group
 */
public class Main {
    private static final Logger log = LoggerFactory.getLogger(Main.class);

    public static final Path CONFIG_DIRECTORY = Path.of("conf");
    public static final Path IMAGE_DIRECTORY = Path.of("img");
    public static final Path SOUND_DIRECTORY = Path.of("sound");
    public static final Path SETTINGS_FILE = CONFIG_DIRECTORY.resolve("settings.properties");
    public static final Path LOGGING_FILE = CONFIG_DIRECTORY.resolve("logging.properties");
    public static final Path ICON_FILE = IMAGE_DIRECTORY.resolve("icon.png");

    private static final String[] ACTIONS_FILENAMES = {
            "actions.xml", "動作.xml", "one.xml", "1.xml"
    };

    private static final String[] BEHAVIORS_FILENAMES = {
            "behaviors.xml", "behavior.xml", "行動.xml", "two.xml", "2.xml"
    };

    public static final String[] EMPTY_STRING_ARRAY = new String[0];

    static {
        try (InputStream input = Files.newInputStream(LOGGING_FILE)) {
            LogManager.getLogManager().readConfiguration(input);
        } catch (final IOException | SecurityException e) {
            log.error("Failed to load log properties", e);
        }
    }

    private static final Main INSTANCE = new Main();
    private final Manager manager = new Manager();
    private final List<String> activeImageSets = new ArrayList<>();
    private final Map<String, Configuration> configurations = new ConcurrentHashMap<>();
    private final Collection<String> failedConfigurations = new ArrayList<>();
    private final Settings settings = new Settings();
    private ResourceBundle languageBundle;
    private static BufferedImage icon;
    private static JFrame frame;
    private final TrayMenu trayMenu = new TrayMenu();
    private JDialog form;
    private JFrame linuxControls;

    public static Main getInstance() {
        return INSTANCE;
    }

    static JFrame getFrame() {
        return frame;
    }

    public static void showError(String message) {
        showError(message, null);
    }

    public static void showError(String message, Throwable exception) {
        showError(frame, message, exception);
    }

    public static void showError(Component parentComponent, String message) {
        showError(parentComponent, message, null);
    }

    public static void showError(Component parentComponent, String message, Throwable exception) {
        ResourceBundle languageBundle = INSTANCE.languageBundle;
        if (exception != null) {
            StringBuilder messageBuilder = new StringBuilder(message);
            do {
                Class<? extends Throwable> exceptionClass = exception.getClass();
                if (Objects.equals(exceptionClass.getModule(), Main.class.getModule()) &&
                        exceptionClass != com.group_finity.mascot.platform.x11.X.X11Exception.class) {
                    messageBuilder.append(System.lineSeparator()).append(exception.getMessage());
                } else if (exception instanceof SAXParseException sax) {
                    messageBuilder.append(System.lineSeparator()).append("Line ").append(sax.getLineNumber()).append(": ").append(exception.getMessage());
                } else {
                    messageBuilder.append(System.lineSeparator()).append(exception);
                }
                exception = exception.getCause();
            }
            while (exception != null);
            messageBuilder.append(System.lineSeparator()).append(languageBundle == null ?
                    "See log for more details." : languageBundle.getString("SeeLogForDetails"));
            message = messageBuilder.toString();
        }
        String title = languageBundle == null ? "Error" : languageBundle.getString("Error");
        JOptionPane.showMessageDialog(parentComponent, message, title, JOptionPane.ERROR_MESSAGE);
    }

    public static void main(String[] args) {
        if (args != null) {
            NeuroExtras.forceChooser = Arrays.asList(args).contains("--choose");
        }
        try {
            SwingUtilities.invokeAndWait(() -> {
                updateLookAndFeel();
                frame = new JFrame();
                frame.setIconImage(getIcon());
            });
        } catch (InterruptedException | InvocationTargetException e) {
            throw new RuntimeException(e);
        }
        OsThemeDetector.getDetector().registerListener(Main::updateLookAndFeel);

        try {
            INSTANCE.run();
        } catch (OutOfMemoryError err) {
            log.error("Out of memory. There are probably too many "
                    + "Shimeji mascots in the image folder for your computer to handle. "
                    + "Select fewer image sets or move some to the "
                    + "img/unused folder and try again.", err);
            showError("""
                    Out of memory. There are probably too many
                    Shimeji mascots for your computer to handle.
                    Select fewer image sets or move some to the
                    img/unused folder and try again.""");
            System.exit(0);
        }
    }

    public void run() {
        settings.load(SETTINGS_FILE);

        Runtime.getRuntime().addShutdownHook(new Thread(() -> settings.save(SETTINGS_FILE)));

        if (!settings.getProperties().containsKey("Language") || settings.getProperties().getProperty("Language", "").trim().isEmpty()) {
            settings.getProperties().setProperty("Language", com.group_finity.mascot.neuro.Lang.engine());
            settings.syncFieldsFromProperties();
            updateConfigFile();
        }

        loadLanguage(settings.language);

        NeuroExtras.reload();
        NeuroExtras.loadStartupAnchors();

        if (!settings.alwaysShowShimejiChooser && !NeuroExtras.forceChooser && !settings.activeImageSets.isEmpty()) {
            for (String set : settings.activeImageSets) {
                String trimmed = set.trim();
                if (trimmed.isEmpty() || NeuroExtras.isFormSet(trimmed) || !NeuroExtras.isUsableSet(trimmed)) {
                    continue;
                }
                activeImageSets.add(trimmed);
            }
        }

        loadSelectedConfigurations();
        loadFormSets();

        try {
            SwingUtilities.invokeAndWait(this::createTrayIcon);
        } catch (InterruptedException | InvocationTargetException e) {
            throw new RuntimeException(e);
        }

        if (settings.windowedMode) {
            try {
                SwingUtilities.invokeAndWait(() -> NativeFactory.getInstance().getEnvironment().init());
            } catch (InterruptedException | InvocationTargetException e) {
                throw new RuntimeException(e);
            }
        } else {
            NativeFactory.getInstance().getEnvironment().init();
        }

        createActiveImageSetMascots();
        NeuroExtras.startupFinished(manager);
        manager.start();
        com.group_finity.mascot.neuro.Brain.start();
    }

    /** Load form sets (e.g. Weuron, Neuron's witch form) without spawning them, so Transform can use them. */
    void loadFormSets() {
        for (String f : NeuroExtras.FORM_SETS) {
            try {
                if (activeImageSets.contains(f) || configurations.containsKey(f) || !NeuroExtras.isUsableSet(f)) {
                    continue;
                }
                if (loadConfiguration(f)) {
                    log.info("NeuroForms: loaded form set {} (not spawned)", f);
                } else {
                    configurations.remove(f);
                }
            } catch (Exception e) {
                log.warn("Failed to load form set {}", f, e);
            }
        }
    }

    private void loadSelectedConfigurations() {
        Runnable runnable = null;
        do {
            if (activeImageSets.isEmpty()) {
                if (runnable == null) {
                    runnable = () -> {
                        List<String> selectedImageSets = new ImageSetChooser(frame, true).display();
                        if (selectedImageSets == null) {
                            exit();
                        } else {
                            selectedImageSets.removeIf(s0 -> NeuroExtras.isFormSet(s0) || !NeuroExtras.isUsableSet(s0));
                            activeImageSets.addAll(selectedImageSets);
                        }
                    };
                }
                try {
                    SwingUtilities.invokeAndWait(runnable);
                } catch (InterruptedException | InvocationTargetException e) {
                    throw new RuntimeException(e);
                }
            }

            for (int index = 0; index < activeImageSets.size(); index++) {
                String imageSet = activeImageSets.get(index);
                if (!loadConfiguration(imageSet)) {
                    activeImageSets.remove(imageSet);
                    index--;
                }
            }
            failedConfigurations.clear();
        } while (activeImageSets.isEmpty());
    }

    private boolean loadConfiguration(final String imageSet) {
        if (configurations.containsKey(imageSet)) {
            return true;
        } else if (failedConfigurations.contains(imageSet)) {
            return false;
        }
        try {
            Path actionsFile = getActionsFilePath(imageSet);
            log.info("Reading action file \"{}\" for image set \"{}\"", actionsFile, imageSet);

            DocumentBuilderFactory builderFactory = DocumentBuilderFactory.newInstance();
            builderFactory.setIgnoringComments(true);
            DocumentBuilder builder = builderFactory.newDocumentBuilder();

            final Document actionsDocument;
            try (InputStream input = Files.newInputStream(actionsFile)) {
                actionsDocument = builder.parse(input);
            }

            Configuration configuration = new Configuration();
            Entry actionsEntry = new Entry(actionsDocument.getDocumentElement());
            configuration.load(actionsEntry, imageSet);
            ResourceBundle actionsSchema = configuration.getSchema();

            Path behaviorsFile = getBehaviorsFilePath(imageSet);
            log.info("Reading behavior file \"{}\" for image set \"{}\"", behaviorsFile, imageSet);

            final Document behaviorsDocument;
            try (InputStream input = Files.newInputStream(behaviorsFile)) {
                behaviorsDocument = builder.parse(input);
            }

            configuration.load(new Entry(behaviorsDocument.getDocumentElement()), imageSet);

            try {
                Path infoFile = getInfoFilePath(imageSet);
                log.info("Reading information file \"{}\" for image set \"{}\"", infoFile, imageSet);

                final Document infoDocument;
                try (InputStream input = Files.newInputStream(infoFile)) {
                    infoDocument = builder.parse(input);
                }

                configuration.load(new Entry(infoDocument.getDocumentElement()), imageSet);
            } catch (FileNotFoundException ignored) {
                // Information file is optional
            }

            configuration.validate();
            configurations.put(imageSet, configuration);

            // Determine dependencies and any BornMascot / TransformMascot child sets
            configuration.readDependencies(actionsSchema);
            for (String dependency : configuration.getDependencies()) {
                if (!configurations.containsKey(dependency) && NeuroExtras.isUsableSet(dependency)) {
                    loadConfiguration(dependency);
                }
            }
            NodeList nodes = actionsDocument.getElementsByTagName("Action");
            for (int i = 0; i < nodes.getLength(); i++) {
                org.w3c.dom.Node n = nodes.item(i);
                if (n instanceof org.w3c.dom.Element el) {
                    String born = el.getAttribute("BornMascot");
                    if (born != null && !born.isEmpty() && !configurations.containsKey(born) && NeuroExtras.isUsableSet(born)) {
                        loadConfiguration(born);
                    }
                    String transform = el.getAttribute("TransformMascot");
                    if (transform != null && !transform.isEmpty() && !configurations.containsKey(transform) && NeuroExtras.isUsableSet(transform)) {
                        loadConfiguration(transform);
                    }
                }
            }

            return true;
        } catch (IOException | ParserConfigurationException | SAXException | ConfigurationException |
                 RuntimeException e) {
            log.error("Failed to load configuration for image set \"{}\"", imageSet, e);
            configurations.remove(imageSet);
            ImagePairs.removeAll(imageSet);
            Sounds.removeAll(imageSet);
            failedConfigurations.add(imageSet);
            String lost = NeuroExtras.filesLost(imageSet);
            if (lost != null) {
                if (!lost.isEmpty()) {
                    showError(lost);
                }
                return false;
            }
            showError(String.format(languageBundle.getString("FailedLoadConfigErrorMessage"), imageSet), e);
        }

        return false;
    }

    public static Path getActionsFilePath(String imageSet) throws FileNotFoundException {
        Path[] configDirs = {
                IMAGE_DIRECTORY.resolve(imageSet).resolve(CONFIG_DIRECTORY),
                CONFIG_DIRECTORY.resolve(imageSet),
                CONFIG_DIRECTORY
        };

        for (Path dir : configDirs) {
            for (String name : ACTIONS_FILENAMES) {
                Path filePath = dir.resolve(name);
                if (Files.isRegularFile(filePath)) {
                    return filePath;
                }
            }
        }

        throw new FileNotFoundException("Could not find action file for image set: " + imageSet);
    }

    public static Path getBehaviorsFilePath(String imageSet) throws FileNotFoundException {
        Path[] configDirs = {
                IMAGE_DIRECTORY.resolve(imageSet).resolve(CONFIG_DIRECTORY),
                CONFIG_DIRECTORY.resolve(imageSet),
                CONFIG_DIRECTORY
        };

        for (Path dir : configDirs) {
            for (String name : BEHAVIORS_FILENAMES) {
                Path filePath = dir.resolve(name);
                if (Files.isRegularFile(filePath)) {
                    return filePath;
                }
            }
        }

        throw new FileNotFoundException("Could not find behavior file for image set: " + imageSet);
    }

    public static Path getInfoFilePath(String imageSet) throws FileNotFoundException {
        Path[] configDirs = {
                IMAGE_DIRECTORY.resolve(imageSet).resolve(CONFIG_DIRECTORY),
                CONFIG_DIRECTORY.resolve(imageSet),
                CONFIG_DIRECTORY
        };

        for (Path dir : configDirs) {
            Path filePath = dir.resolve("info.xml");
            if (Files.isRegularFile(filePath)) {
                return filePath;
            }
        }

        throw new FileNotFoundException("Could not find information file for image set: " + imageSet);
    }

    public static Path getSoundFilePath(String imageSet, String soundFile) throws FileNotFoundException {
        Path[] soundDirs = {
                IMAGE_DIRECTORY.resolve(imageSet).resolve(SOUND_DIRECTORY),
                SOUND_DIRECTORY.resolve(imageSet),
                SOUND_DIRECTORY
        };

        for (Path dir : soundDirs) {
            Path filePath = dir.resolve(soundFile);
            if (Files.isRegularFile(filePath)) {
                return filePath;
            }
        }

        throw new FileNotFoundException("Could not find sound file \"" + soundFile + "\" for image set \"" + imageSet + '"');
    }

    void createActiveImageSetMascots() {
        for (String imageSet : activeImageSets) {
            Configuration config = configurations.get(imageSet);
            if (config != null && config.getSplashImagePath() != null &&
                    (settings.alwaysShowInformationScreen || !settings.informationDismissed.contains(imageSet))) {
                SwingUtilities.invokeLater(() -> {
                    InformationWindow info = new InformationWindow();
                    info.init(imageSet, config);
                    info.display();
                });
                setMascotInformationDismissed(imageSet);
            }
            createMascot(imageSet);
        }
    }

    private void createTrayIcon() {
        log.info("create a tray icon");
        if (com.sun.jna.Platform.isLinux()) {
            createLinuxControls();
            return;
        }
        BufferedImage image = getIcon();
        try {
            String tooltip = settings.shimejiEeNameOverride.isEmpty()
                    ? languageBundle.getString("ShimejiEE") : settings.shimejiEeNameOverride;
            final TrayIcon trayIcon = new TrayIcon(image, tooltip);
            trayIcon.addMouseListener(new MouseListener() {
                @Override public void mouseClicked(MouseEvent e) {}
                @Override public void mousePressed(MouseEvent e) {}
                @Override public void mouseEntered(MouseEvent e) {}
                @Override public void mouseExited(MouseEvent e) {}

                @Override
                public void mouseReleased(MouseEvent event) {
                    if (event.isPopupTrigger()) {
                        if (Main.this.form != null) {
                            Main.this.form.dispose();
                        }
                        Main.this.form = new JDialog(frame, false);
                        final JPanel panel = new JPanel();
                        panel.setBorder(new EmptyBorder(5, 5, 5, 5));
                        Main.this.form.add(panel);

                        JButton btnCallShimeji = new JButton(languageBundle.getString("CallShimeji"));
                        btnCallShimeji.addActionListener(e17 -> {
                            Main.this.createMascot();
                            Main.this.form.dispose();
                        });
                        JButton btnFollowCursor = new JButton(languageBundle.getString("FollowCursor"));
                        btnFollowCursor.addActionListener(e16 -> {
                            Main.this.getManager().setBehaviorAll(UserBehavior.BEHAVIORNAME_CHASEMOUSE);
                            Main.this.form.dispose();
                        });
                        JButton btnReduceToOne = new JButton(languageBundle.getString("ReduceToOne"));
                        btnReduceToOne.addActionListener(e15 -> {
                            Main.this.getManager().remainOne();
                            Main.this.form.dispose();
                        });
                        JButton btnRestoreWindows = new JButton(languageBundle.getString("RestoreWindows"));
                        btnRestoreWindows.addActionListener(e14 -> {
                            com.group_finity.mascot.neuro.Reach.restore(NativeFactory.getInstance().getEnvironment());
                            Main.this.form.dispose();
                        });
                        final JButton btnAllowedBehaviours = new JButton(languageBundle.getString("AllowedBehaviours"));
                        btnAllowedBehaviours.addMouseListener(new MouseListener() {
                            @Override public void mouseClicked(MouseEvent e) {}
                            @Override public void mousePressed(MouseEvent e) {}
                            @Override public void mouseReleased(MouseEvent e) { btnAllowedBehaviours.setEnabled(true); }
                            @Override public void mouseEntered(MouseEvent e) {}
                            @Override public void mouseExited(MouseEvent e) {}
                        });
                        btnAllowedBehaviours.addActionListener(e13 -> {
                            JCheckBoxMenuItem breedingMenu = new JCheckBoxMenuItem(languageBundle.getString("BreedingCloning"), settings.breeding);
                            breedingMenu.addItemListener(e -> {
                                breedingMenu.setState(toggleBooleanSetting("Breeding", true));
                                updateConfigFile();
                                btnAllowedBehaviours.setEnabled(true);
                            });
                            JCheckBoxMenuItem transientMenu = new JCheckBoxMenuItem(languageBundle.getString("BreedingTransient"), settings.transients);
                            transientMenu.addItemListener(e -> {
                                transientMenu.setState(toggleBooleanSetting("Transients", true));
                                updateConfigFile();
                                btnAllowedBehaviours.setEnabled(true);
                            });
                            JCheckBoxMenuItem transformationMenu = new JCheckBoxMenuItem(languageBundle.getString("Transformation"), settings.transformation);
                            transformationMenu.addItemListener(e -> {
                                transformationMenu.setState(toggleBooleanSetting("Transformation", true));
                                updateConfigFile();
                                btnAllowedBehaviours.setEnabled(true);
                            });
                            JCheckBoxMenuItem throwingMenu = new JCheckBoxMenuItem(languageBundle.getString("ThrowingWindows"), settings.throwing);
                            throwingMenu.addItemListener(e -> {
                                throwingMenu.setState(toggleBooleanSetting("Throwing", true));
                                updateConfigFile();
                                btnAllowedBehaviours.setEnabled(true);
                            });
                            JCheckBoxMenuItem soundsMenu = new JCheckBoxMenuItem(languageBundle.getString("SoundEffects"), settings.sounds);
                            soundsMenu.addItemListener(e -> {
                                boolean result = toggleBooleanSetting("Sounds", true);
                                soundsMenu.setState(result);
                                if (!result) {
                                    Sounds.stopAll();
                                }
                                updateConfigFile();
                                btnAllowedBehaviours.setEnabled(true);
                            });
                            JCheckBoxMenuItem multiscreenMenu = new JCheckBoxMenuItem(languageBundle.getString("Multiscreen"), settings.multiscreen);
                            multiscreenMenu.addItemListener(e -> {
                                multiscreenMenu.setState(toggleBooleanSetting("Multiscreen", true));
                                updateConfigFile();
                                btnAllowedBehaviours.setEnabled(true);
                            });
                            JPopupMenu behaviourPopup = new JPopupMenu();
                            behaviourPopup.add(breedingMenu);
                            try {
                                JCheckBoxMenuItem neuroTemp = new JCheckBoxMenuItem("暫時分身（會自己消失）", com.group_finity.mascot.neuro.NeuroCfg.on("TempClones"));
                                neuroTemp.addItemListener(e -> {
                                    com.group_finity.mascot.neuro.NeuroCfg.setAndStore("TempClones", Boolean.toString(neuroTemp.getState()));
                                    btnAllowedBehaviours.setEnabled(true);
                                });
                                behaviourPopup.add(neuroTemp);
                            } catch (Throwable ignored) {}
                            behaviourPopup.add(transientMenu);
                            behaviourPopup.add(transformationMenu);
                            behaviourPopup.add(throwingMenu);
                            behaviourPopup.add(soundsMenu);
                            behaviourPopup.add(multiscreenMenu);
                            behaviourPopup.addPopupMenuListener(new PopupMenuListener() {
                                @Override public void popupMenuWillBecomeVisible(PopupMenuEvent e) {}
                                @Override public void popupMenuCanceled(PopupMenuEvent e) {}
                                @Override
                                public void popupMenuWillBecomeInvisible(PopupMenuEvent e) {
                                    if (panel.getMousePosition() != null) {
                                        btnAllowedBehaviours.setEnabled(panel.getMousePosition().x <= btnAllowedBehaviours.getX()
                                                || panel.getMousePosition().x >= btnAllowedBehaviours.getX() + btnAllowedBehaviours.getWidth()
                                                || panel.getMousePosition().y <= btnAllowedBehaviours.getY()
                                                || panel.getMousePosition().y >= btnAllowedBehaviours.getY() + btnAllowedBehaviours.getHeight());
                                    } else {
                                        btnAllowedBehaviours.setEnabled(true);
                                    }
                                }
                            });
                            try { com.group_finity.mascot.neuro.NeuroMenus.style(behaviourPopup); } catch (Throwable ignored) {}
                            behaviourPopup.show(btnAllowedBehaviours, btnAllowedBehaviours.getWidth(), 0);
                            btnAllowedBehaviours.requestFocusInWindow();
                        });
                        final JButton btnNeuroOptions = new JButton(NeuroExtras.t("NeuroOptions", "Neuro options"));
                        btnNeuroOptions.addActionListener(eventN -> {
                            JPopupMenu neuroPopup = NeuroExtras.buildMenu(() -> btnNeuroOptions.setEnabled(true));
                            try { com.group_finity.mascot.neuro.NeuroMenus.style(neuroPopup); } catch (Throwable ignored) {}
                            neuroPopup.show(btnNeuroOptions, btnNeuroOptions.getWidth(), 0);
                        });
                        JButton btnChooseShimeji = new JButton(languageBundle.getString("ChooseShimeji"));
                        btnChooseShimeji.addActionListener(e12 -> {
                            Main.this.form.dispose();
                            Main.this.neuroChooseShimeji();
                        });
                        JButton btnSettings = new JButton(languageBundle.getString("Settings"));
                        btnSettings.addActionListener(e1 -> {
                            Main.this.form.dispose();
                            try {
                                com.group_finity.mascot.neuro.NeuroUi.showSettings("桌寵基本");
                            } catch (Throwable neuroErr) {
                                Main.this.neuroLegacySettings();
                            }
                        });
                        final JButton btnLanguage = new JButton(languageBundle.getString("Language"));
                        btnLanguage.addActionListener(e -> {
                            Main.this.form.dispose();
                            com.group_finity.mascot.neuro.NeuroUi.showSettings("語言");
                        });
                        JButton btnPauseAll = new JButton(getManager().isPaused()
                                ? languageBundle.getString("ResumeAnimations") : languageBundle.getString("PauseAnimations"));
                        btnPauseAll.addActionListener(e -> {
                            Main.this.form.dispose();
                            getManager().togglePauseAll();
                        });
                        JButton btnDismissAll = new JButton(languageBundle.getString("DismissAll"));
                        btnDismissAll.addActionListener(e -> Main.this.exit());

                        boolean neuroStyled = false;
                        try {
                            btnSettings.setText("設定…");
                            btnDismissAll.setText("全部關閉（結束桌寵）");
                            btnDismissAll.putClientProperty(com.group_finity.mascot.neuro.NeuroMenus.DANGER_KEY, Boolean.TRUE);
                            btnAllowedBehaviours.setText(btnAllowedBehaviours.getText() + "  ›");
                            btnNeuroOptions.setText(btnNeuroOptions.getText() + "  ›");
                            btnLanguage.setText(btnLanguage.getText() + "…");
                            Main.this.form.setUndecorated(true);
                            com.group_finity.mascot.neuro.NeuroMenus.styleTrayForm(Main.this.form, com.group_finity.mascot.neuro.UiArt.get("avatar_evil_wink"),
                                    new JComponent[]{btnCallShimeji, btnFollowCursor, btnReduceToOne, btnRestoreWindows, null,
                                            btnSettings, btnAllowedBehaviours, btnNeuroOptions, btnChooseShimeji, btnLanguage, null, btnPauseAll, btnDismissAll});
                            neuroStyled = true;
                        } catch (Throwable neuroErr) {
                            log.warn("neuro tray style", neuroErr);
                        }
                        if (!neuroStyled) {
                            float menuScaling = Float.parseFloat(getProperties().getProperty("MenuDPI", "96")) / 96.0f;
                            panel.setLayout(new GridBagLayout());
                            GridBagConstraints gridBag = new GridBagConstraints();
                            gridBag.fill = GridBagConstraints.HORIZONTAL;
                            gridBag.gridx = 0;
                            gridBag.gridy = 0;
                            panel.add(btnCallShimeji, gridBag);
                            gridBag.insets = new Insets((int) (5.0f * menuScaling), 0, 0, 0);
                            ++gridBag.gridy;
                            panel.add(btnFollowCursor, gridBag);
                            ++gridBag.gridy;
                            panel.add(btnReduceToOne, gridBag);
                            ++gridBag.gridy;
                            panel.add(btnRestoreWindows, gridBag);
                            ++gridBag.gridy;
                            panel.add(new JSeparator(), gridBag);
                            ++gridBag.gridy;
                            panel.add(btnAllowedBehaviours, gridBag);
                            ++gridBag.gridy;
                            panel.add(btnNeuroOptions, gridBag);
                            ++gridBag.gridy;
                            panel.add(btnChooseShimeji, gridBag);
                            ++gridBag.gridy;
                            panel.add(btnSettings, gridBag);
                            ++gridBag.gridy;
                            panel.add(btnLanguage, gridBag);
                            ++gridBag.gridy;
                            panel.add(new JSeparator(), gridBag);
                            ++gridBag.gridy;
                            panel.add(btnPauseAll, gridBag);
                            ++gridBag.gridy;
                            panel.add(btnDismissAll, gridBag);
                            Main.this.form.setIconImage(getIcon());
                            Main.this.form.setTitle(languageBundle.getString("ShimejiEE"));
                            Main.this.form.setDefaultCloseOperation(WindowConstants.DISPOSE_ON_CLOSE);
                            Main.this.form.setAlwaysOnTop(true);
                        }
                        Main.this.form.pack();
                        Main.this.form.setLocation(event.getPoint().x - Main.this.form.getWidth(), event.getPoint().y - Main.this.form.getHeight());
                        Rectangle screen = GraphicsEnvironment.getLocalGraphicsEnvironment().getMaximumWindowBounds();
                        if (Main.this.form.getX() < screen.getX()) {
                            Main.this.form.setLocation(event.getPoint().x, Main.this.form.getY());
                        }
                        if (Main.this.form.getY() < screen.getY()) {
                            Main.this.form.setLocation(Main.this.form.getX(), event.getPoint().y);
                        }
                        Main.this.form.setVisible(true);
                        Main.this.form.setMinimumSize(Main.this.form.getSize());
                    } else if (event.getButton() == MouseEvent.BUTTON1) {
                        Main.this.createMascot();
                    } else if (event.getButton() == MouseEvent.BUTTON2 && event.getClickCount() == 2) {
                        if (getManager().isExitOnLastRemoved()) {
                            getManager().setExitOnLastRemoved(false);
                            getManager().disposeAll();
                        } else {
                            createActiveImageSetMascots();
                            getManager().setExitOnLastRemoved(true);
                        }
                    }
                }
            });
            SystemTray.getSystemTray().add(trayIcon);
        } catch (AWTException | UnsupportedOperationException e) {
            log.error("Failed to create tray icon", e);
            showError(languageBundle.getString("FailedDisplaySystemTrayErrorMessage"), e);
            exit();
        }
    }

    private void showLinuxControls() {
        if (linuxControls == null) createLinuxControls();
        linuxControls.setVisible(true);
        linuxControls.setExtendedState(Frame.NORMAL);
        linuxControls.toFront();
    }

    private void createLinuxControls() {
        if (linuxControls != null) return;
        linuxControls = new JFrame("NeuroPet");
        linuxControls.setDefaultCloseOperation(WindowConstants.DO_NOTHING_ON_CLOSE);
        linuxControls.addWindowListener(new java.awt.event.WindowAdapter() {
            @Override
            public void windowClosing(java.awt.event.WindowEvent e) {
                linuxControls.setExtendedState(Frame.ICONIFIED);
            }
        });
        linuxControls.setIconImage(getIcon());
        JPanel controls = new JPanel(new GridLayout(0, 1, 8, 8));
        controls.setBorder(new EmptyBorder(12, 12, 12, 12));
        JButton settingsBtn = new JButton(languageBundle.getString("Settings"));
        settingsBtn.addActionListener(e -> com.group_finity.mascot.neuro.NeuroUi.showSettings("桌寵基本"));
        JButton chooseBtn = new JButton(languageBundle.getString("ChooseShimeji"));
        chooseBtn.addActionListener(e -> neuroChooseShimeji());
        JButton summonBtn = new JButton(languageBundle.getString("CallShimeji"));
        summonBtn.addActionListener(e -> createMascot());
        JButton pauseBtn = new JButton(languageBundle.getString("PauseAnimations"));
        pauseBtn.addActionListener(e -> {
            getManager().togglePauseAll();
            pauseBtn.setText(languageBundle.getString(getManager().isPaused() ?
                    "ResumeAnimations" : "PauseAnimations"));
        });
        JButton exitBtn = new JButton(languageBundle.getString("DismissAll"));
        exitBtn.addActionListener(e -> exit());
        for (JButton b : new JButton[]{settingsBtn, chooseBtn, summonBtn, pauseBtn, exitBtn}) controls.add(b);
        linuxControls.setContentPane(controls);
        linuxControls.pack();
        linuxControls.setLocationRelativeTo(null);
        linuxControls.setVisible(true);
        linuxControls.setExtendedState(Frame.ICONIFIED);
        com.group_finity.mascot.neuro.LinuxTray.start(command -> {
            switch (command) {
                case "OPEN" -> showLinuxControls();
                case "SETTINGS" -> settingsBtn.doClick();
                case "SUMMON" -> summonBtn.doClick();
                case "PAUSE" -> pauseBtn.doClick();
                case "EXIT" -> exitBtn.doClick();
                default -> {}
            }
        }, this::createLinuxAwtTray, settingsBtn.getText(), summonBtn.getText(),
                "Pause / resume", exitBtn.getText());
    }

    private void createLinuxAwtTray() {
        if (!SystemTray.isSupported()) {
            log.info("System tray unavailable; use the NeuroPet taskbar window");
            return;
        }
        try {
            PopupMenu menu = new PopupMenu();
            MenuItem open = new MenuItem("NeuroPet");
            open.addActionListener(e -> SwingUtilities.invokeLater(this::showLinuxControls));
            MenuItem preferences = new MenuItem(languageBundle.getString("Settings"));
            preferences.addActionListener(e -> SwingUtilities.invokeLater(
                    () -> com.group_finity.mascot.neuro.NeuroUi.showSettings("桌寵基本")));
            MenuItem quit = new MenuItem(languageBundle.getString("DismissAll"));
            quit.addActionListener(e -> SwingUtilities.invokeLater(this::exit));
            menu.add(open);
            menu.add(preferences);
            menu.addSeparator();
            menu.add(quit);
            Image trayImage = linuxControls.getIconImage();
            if (trayImage == null) trayImage = getIcon();
            TrayIcon tray = new TrayIcon(trayImage, "NeuroPet", menu);
            tray.setImageAutoSize(true);
            tray.addActionListener(e -> SwingUtilities.invokeLater(this::showLinuxControls));
            SystemTray.getSystemTray().add(tray);
        } catch (AWTException | UnsupportedOperationException e) {
            log.info("Tray unavailable; use the NeuroPet taskbar window", e);
        }
    }

    // ---------------------------------------------------------------- hooks for the Neuro settings window

    public void neuroChooseShimeji() {
        ImageSetChooser chooser = new ImageSetChooser(frame, true);
        chooser.setIconImage(getIcon());
        setActiveImageSets(chooser.display());
    }

    /** The original Shimeji-ee settings window (interactive windows list, environment, ...). */
    public void neuroLegacySettings() {
        SettingsWindow dialog = new SettingsWindow(frame, true);
        dialog.setIconImage(getIcon());
        dialog.init();
        if (dialog.display()) {
            settings.save(SETTINGS_FILE);
            if (dialog.isEnvironmentReloadRequired() || dialog.getMascotImageChangeFlags() != 0) {
                neuroReloadMascots(dialog.isEnvironmentReloadRequired());
            }
            if (dialog.isInteractiveWindowReloadRequired()) {
                NativeFactory.getInstance().getEnvironment().refreshCache();
            }
        }
    }

    /** Rebuilds every mascot (after scale / filter / environment changes). */
    public void neuroReloadMascots(boolean environment) {
        if (environment) {
            NativeFactory.getInstance().getEnvironment().dispose();
            NativeFactory.resetInstance();
        }
        boolean isExit = manager.isExitOnLastRemoved();
        manager.setExitOnLastRemoved(false);
        manager.disposeAll();
        ImagePairs.clear();
        Sounds.clear();
        configurations.clear();
        for (int i = 0; i < activeImageSets.size(); i++) {
            String imageSet = activeImageSets.get(i);
            if (!loadConfiguration(imageSet)) {
                activeImageSets.remove(i);
                i--;
            }
        }
        loadFormSets();
        for (String imageSet : activeImageSets) {
            createMascot(imageSet);
        }
        manager.setExitOnLastRemoved(isExit);
    }

    public void createMascot() {
        int length = activeImageSets.size();
        if (length == 0) {
            return;
        }
        int random = (int) (length * Math.random());
        createMascot(activeImageSets.get(random));
    }

    public void createMascot(String imageSet) {
        log.info("Creating mascot with image set \"{}\"", imageSet);
        final Mascot mascot = new Mascot(imageSet);
        Point remembered = NeuroExtras.takeStartupAnchor(imageSet);
        mascot.getAnchor().setLocation(remembered != null ? remembered : new Point(-4000, -4000));
        mascot.setLookRight(Math.random() < 0.5);

        try {
            mascot.setBehavior(getConfiguration(imageSet).buildNextBehavior(null, mascot));
            manager.add(mascot);
        } catch (final BehaviorInstantiationException | BehaviorExecutionException e) {
            log.error("Failed to initialize the first action for mascot \"{}\"", mascot, e);
            showError(String.format(languageBundle.getString("FailedInitialiseFirstActionErrorMessage"), mascot), e);
            mascot.dispose();
        } catch (RuntimeException e) {
            log.error("Could not create mascot \"{}\"", mascot, e);
            showError(String.format(languageBundle.getString("CouldNotCreateShimejiErrorMessage"), imageSet), e);
            mascot.dispose();
        }
    }

    /** The menus of the original program in another language (conf/language_*.properties). */
    public void neuroLanguage(String tag) {
        getProperties().setProperty("Language", tag);
        settings.syncFieldsFromProperties();
        loadLanguage(settings.language);
        updateConfigFile();
    }

    void loadLanguage(Locale locale) {
        try {
            URL[] urls = {CONFIG_DIRECTORY.toUri().toURL()};
            try (URLClassLoader loader = new URLClassLoader(urls)) {
                languageBundle = ResourceBundle.getBundle("language", locale, loader);
            }
        } catch (IOException e) {
            log.error("Failed to load language file for locale {}", locale.toLanguageTag(), e);
            showError("The language file for locale " + locale.toLanguageTag() + " could not be loaded. Ensure that you have the latest Shimeji language.properties in your conf directory.");
            exit();
        }
    }

    private void setMascotInformationDismissed(final String imageSet) {
        if (!settings.informationDismissed.contains(imageSet)) {
            settings.informationDismissed.add(imageSet);
        }
    }

    public void setMascotBehaviorEnabled(final String name, final Mascot mascot, boolean enabled) {
        List<String> list;
        if (settings.disabledBehaviors.containsKey(mascot.getImageSet())) {
            list = settings.disabledBehaviors.get(mascot.getImageSet());
        } else {
            list = new ArrayList<>();
        }

        if (list.contains(name) && enabled) {
            list.remove(name);
        } else if (!list.contains(name) && !enabled) {
            list.add(name);
        }

        if (list.isEmpty()) {
            settings.disabledBehaviors.remove(mascot.getImageSet());
        } else {
            settings.disabledBehaviors.put(mascot.getImageSet(), list);
        }
    }

    private boolean toggleBooleanSetting(String propertyName, boolean defaultValue) {
        boolean next = !Boolean.parseBoolean(getProperties().getProperty(propertyName, Boolean.toString(defaultValue)));
        getProperties().setProperty(propertyName, Boolean.toString(next));
        settings.syncFieldsFromProperties();
        return next;
    }

    public void updateConfigFile() {
        settings.syncFieldsFromProperties();
        settings.save(SETTINGS_FILE);
    }

    void reloadAllImageSets() {
        boolean isExit = manager.isExitOnLastRemoved();
        manager.setExitOnLastRemoved(false);
        manager.disposeAll();

        ImagePairs.clear();
        Sounds.clear();
        configurations.clear();

        loadSelectedConfigurations();
        loadFormSets();
        createActiveImageSetMascots();

        manager.setExitOnLastRemoved(isExit);
    }

    void reloadAllImagePairs() {
        final double scaling = settings.scaling;
        final Filter filter = settings.filter;
        final double opacity = settings.opacity;
        for (String imageSet : configurations.keySet()) {
            try {
                ImagePairs.reloadAll(imageSet, scaling, filter, opacity);
            } catch (IOException e) {
                log.error("Failed to reload image pairs for image set \"{}\"", imageSet, e);
                showError(String.format(languageBundle.getString("FailedLoadConfigErrorMessage"), imageSet), e);
                manager.remainNone(imageSet);
                failedConfigurations.add(imageSet);
            }
        }
        manager.markAllDirty();

        if (!failedConfigurations.isEmpty()) {
            Collection<String> newActiveImageSets = new ArrayList<>(activeImageSets);
            newActiveImageSets.removeAll(failedConfigurations);
            failedConfigurations.clear();
            setActiveImageSets(newActiveImageSets);
        }
    }

    void setActiveImageSets(Collection<String> newImageSets) {
        if (newImageSets == null || activeImageSets.equals(newImageSets)) {
            return;
        }
        Collection<String> filtered = new ArrayList<>(newImageSets);
        filtered.removeIf(s0 -> NeuroExtras.isFormSet(s0) || !NeuroExtras.isUsableSet(s0));

        if (activeImageSets.isEmpty()) {
            boolean isExit = manager.isExitOnLastRemoved();
            manager.setExitOnLastRemoved(false);

            activeImageSets.addAll(filtered);
            loadSelectedConfigurations();
            loadFormSets();
            createActiveImageSetMascots();

            manager.setExitOnLastRemoved(isExit);
            return;
        }

        Collection<String> toRemove = new ArrayList<>(activeImageSets);
        toRemove.removeAll(filtered);

        Collection<String> toAdd = new ArrayList<>();
        Collection<String> toRetain = new ArrayList<>();
        for (String imageSet : filtered) {
            if (!activeImageSets.contains(imageSet)) {
                toAdd.add(imageSet);
            }
            if (!toRetain.contains(imageSet)) {
                toRetain.add(imageSet);
            }
            populateCollectionWithDependencies(imageSet, toRetain);
        }
        for (String formSet : NeuroExtras.FORM_SETS) {
            if (configurations.containsKey(formSet) && !toRetain.contains(formSet)) {
                toRetain.add(formSet);
            }
        }

        boolean isExit = manager.isExitOnLastRemoved();
        manager.setExitOnLastRemoved(false);

        for (String r : toRemove) {
            removeActiveImageSet(r, toRetain);
        }
        for (String a : toAdd) {
            addActiveImageSet(a);
        }

        failedConfigurations.clear();

        if (activeImageSets.isEmpty()) {
            loadSelectedConfigurations();
            createActiveImageSetMascots();
        }
        loadFormSets();

        manager.setExitOnLastRemoved(isExit);
    }

    private void populateCollectionWithDependencies(String imageSet, Collection<String> dependencies) {
        if (configurations.containsKey(imageSet)) {
            for (String dependency : configurations.get(imageSet).getDependencies()) {
                if (!dependencies.contains(dependency)) {
                    dependencies.add(dependency);
                    populateCollectionWithDependencies(dependency, dependencies);
                }
            }
        }
    }

    private void removeActiveImageSet(String imageSet, Collection<String> setsToIgnore) {
        activeImageSets.remove(imageSet);
        if (!setsToIgnore.contains(imageSet) && configurations.containsKey(imageSet)) {
            setsToIgnore.add(imageSet);
            manager.remainNone(imageSet);
            Collection<String> dependencies = configurations.get(imageSet).getDependencies();
            configurations.remove(imageSet);
            ImagePairs.removeAll(imageSet);
            Sounds.removeAll(imageSet);

            if (!dependencies.isEmpty()) {
                for (String dependency : dependencies) {
                    removeActiveImageSet(dependency, setsToIgnore);
                }
            }
        }
    }

    private void addActiveImageSet(String imageSet) {
        if (configurations.containsKey(imageSet)) {
            activeImageSets.add(imageSet);
            createMascot(imageSet);
        } else if (!failedConfigurations.contains(imageSet)) {
            if (loadConfiguration(imageSet)) {
                activeImageSets.add(imageSet);
                if (configurations.get(imageSet).getSplashImagePath() != null &&
                        (settings.alwaysShowInformationScreen || !settings.informationDismissed.contains(imageSet))) {
                    InformationWindow info = new InformationWindow();
                    info.init(imageSet, configurations.get(imageSet));
                    info.display();
                    setMascotInformationDismissed(imageSet);
                }
                createMascot(imageSet);
            }
        }
    }

    public Configuration getConfiguration(String imageSet) {
        return configurations.get(imageSet);
    }

    public Manager getManager() {
        return manager;
    }

    public Settings getSettings() {
        return settings;
    }

    public Properties getProperties() {
        return settings.getProperties();
    }

    public ResourceBundle getLanguageBundle() {
        return languageBundle;
    }

    TrayMenu getTrayMenu() {
        return trayMenu;
    }

    public void exit() {
        NeuroExtras.savePositions(manager);
        com.group_finity.mascot.neuro.Brain.shutdown();
        manager.disposeAll();
        manager.stop();
        System.exit(0);
    }

    private static void updateLookAndFeel() {
        final boolean isDark = OsThemeDetector.isSupported() && OsThemeDetector.getDetector().isDark();
        updateLookAndFeel(isDark);
    }

    private static void updateLookAndFeel(boolean isDark) {
        if (!SwingUtilities.isEventDispatchThread()) {
            SwingUtilities.invokeLater(() -> updateLookAndFeel(isDark));
            return;
        }

        if (OS.isFamilyMac()) {
            if (isDark) {
                FlatMacDarkLaf.setup();
            } else {
                FlatMacLightLaf.setup();
            }
            FlatLaf.updateUI();
            return;
        }

        if (isDark) {
            FlatDarkLaf.setup();
        } else {
            FlatLightLaf.setup();
        }
        FlatLaf.updateUI();
    }

    public static BufferedImage getIcon() {
        if (icon != null) {
            return icon;
        }

        if (Files.isRegularFile(ICON_FILE)) {
            try (InputStream input = Files.newInputStream(ICON_FILE)) {
                icon = ImageUtils.toCompatibleImage(ImageIO.read(input));
                return icon;
            } catch (final IOException e) {
                log.warn("Failed to load custom icon file", e);
            }
        }

        try (InputStream input = Objects.requireNonNull(Main.class.getResourceAsStream("/icon.png"))) {
            icon = ImageUtils.toCompatibleImage(ImageIO.read(input));
            return icon;
        } catch (final IOException e) {
            log.warn("Failed to load default icon file", e);
        }

        icon = ImageUtils.createCompatibleImage(16, 16);
        return icon;
    }
}
