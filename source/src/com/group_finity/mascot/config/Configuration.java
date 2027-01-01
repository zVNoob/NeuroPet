package com.group_finity.mascot.config;

import com.group_finity.mascot.Main;
import com.group_finity.mascot.Mascot;
import com.group_finity.mascot.action.Action;
import com.group_finity.mascot.behavior.Behavior;
import com.group_finity.mascot.behavior.UserBehavior;
import com.group_finity.mascot.environment.Area;
import com.group_finity.mascot.script.Variable;
import com.group_finity.mascot.script.VariableException;
import com.group_finity.mascot.script.VariableMap;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.awt.Point;
import java.nio.file.Path;
import java.util.*;

/**
 * Mascot configuration loader and behavior factory, preserving NeuroPet's dynamic weighting,
 * failed-condition reporting, and single-screen positioning on top of Shimeji-Desktop JDK 25.
 *
 * @author Yuki Yamada
 * @author Shimeji-ee Group
 */
public class Configuration {
    private static final Logger log = LoggerFactory.getLogger(Configuration.class);

    private static final ResourceBundle SCHEMA_EN = ResourceBundle.getBundle("schema", Locale.US);
    private static final ResourceBundle SCHEMA_JA = ResourceBundle.getBundle("schema", Locale.JAPAN);

    private final Map<String, String> constants = new LinkedHashMap<>(2);
    private final Map<String, ActionBuilder> actionBuilders = new LinkedHashMap<>();
    private final Map<String, BehaviorBuilder> behaviorBuilders = new LinkedHashMap<>();

    private String displayName;
    private Path previewImagePath;
    private Path splashImagePath;
    private final Map<Contributor.Type, Contributor> contributors = new EnumMap<>(Contributor.Type.class);
    private final Collection<String> dependencies = new HashSet<>();
    private ResourceBundle schema;

    public void load(final Entry configurationNode, final String imageSet) throws ConfigurationException {
        load(configurationNode, imageSet, false);
    }

    public void load(final Entry configurationNode, final String imageSet, boolean onlyLoadInfo) throws ConfigurationException {
        log.debug("Reading configuration file");

        final Map<String, String> information = new HashMap<>(4);
        String chosenSchema = null;

        for (final Entry node : configurationNode.getChildren()) {
            if (node.getName().equals("Information") || node.getName().equals("\u60C5\u5831")) {
                chosenSchema = node.getName().equals("Information") ? "en" : "ja";
                schema = chosenSchema.equals("ja") ? SCHEMA_JA : SCHEMA_EN;
                loadInformation(node);
                continue;
            }
            if (onlyLoadInfo) {
                continue;
            }
            if (node.getName().equals("ActionList") || node.getName().equals("BehaviourList")) {
                chosenSchema = "en";
                break;
            } else if (node.getName().equals("\u52D5\u4F5C\u30EA\u30B9\u30C8") || node.getName().equals("\u884C\u52D5\u30EA\u30B9\u30C8")) {
                chosenSchema = "ja";
                break;
            }
        }

        if (chosenSchema == null) {
            for (final Entry constant : configurationNode.selectChildren("Constant")) {
                chosenSchema = "en";
                break;
            }
        }

        schema = Objects.equals(chosenSchema, "ja") ? SCHEMA_JA : SCHEMA_EN;
        log.debug("Using {} schema", Objects.equals(chosenSchema, "ja") ? "Japanese" : "English");

        if (onlyLoadInfo) {
            return;
        }

        for (final Entry constant : configurationNode.selectChildren(schema.getString("Constant"))) {
            information.put(constant.getAttribute(schema.getString("Name")),
                    constant.getAttribute(schema.getString("Value")));
        }

        for (final Entry list : configurationNode.selectChildren(schema.getString("ActionList"))) {
            log.debug("Reading action list");

            for (final Entry node : list.getChildren()) {
                if (node.getName().equals(schema.getString("Action"))) {
                    final ActionBuilder action = new ActionBuilder(this, node, imageSet);
                    if (actionBuilders.containsKey(action.getName())) {
                        throw new ConfigurationException(String.format(Main.getInstance().getLanguageBundle().getString(
                                "DuplicateActionErrorMessage"), action.getName()));
                    }
                    actionBuilders.put(action.getName(), action);
                }
            }
        }

        for (final Entry list : configurationNode.selectChildren(schema.getString("BehaviourList"))) {
            log.debug("Reading behavior list");
            loadBehaviors(list, new ArrayList<>());
        }

        constants.putAll(information);
    }

    private void loadInformation(final Entry infoNode) {
        List<Entry> children = infoNode.getChildren();
        if (children.isEmpty()) {
            return;
        }
        for (final Entry node : children) {
            String nodeName = node.getName();
            if (nodeName.equals(schema.getString("Name"))) {
                displayName = node.getText();
            } else if (nodeName.equals(schema.getString("PreviewImage"))) {
                previewImagePath = Path.of(node.getText());
            } else if (nodeName.equals(schema.getString("SplashImage"))) {
                splashImagePath = Path.of(node.getText());
            } else if (nodeName.equals(schema.getString("Artist")) ||
                    nodeName.equals(schema.getString("Scripter")) ||
                    nodeName.equals(schema.getString("Commissioner")) ||
                    nodeName.equals(schema.getString("Support"))) {
                Contributor.Type type = null;
                if (nodeName.equals(schema.getString("Artist")))
                    type = Contributor.Type.ARTIST;
                else if (nodeName.equals(schema.getString("Scripter")))
                    type = Contributor.Type.SCRIPTER;
                else if (nodeName.equals(schema.getString("Commissioner")))
                    type = Contributor.Type.COMMISSIONER;
                else if (nodeName.equals(schema.getString("Support")))
                    type = Contributor.Type.SUPPORT;

                String nameText = node.hasAttribute(schema.getString("Name"))
                        ? node.getAttribute(schema.getString("Name")) : null;
                String linkText = node.hasAttribute(schema.getString("URL"))
                        ? node.getAttribute(schema.getString("URL")) : null;

                if (nameText != null) {
                    contributors.put(type, new Contributor(type, nameText, linkText));
                }
            }
        }
    }

    private void loadBehaviors(final Entry list, final List<String> conditions) throws ConfigurationException {
        for (final Entry node : list.getChildren()) {
            if (node.getName().equals(schema.getString("Condition"))) {
                final List<String> newConditions = new ArrayList<>(conditions);
                newConditions.add(node.getAttribute(schema.getString("Condition")));
                loadBehaviors(node, newConditions);
            } else if (node.getName().equals(schema.getString("Behaviour"))) {
                final BehaviorBuilder behavior = new BehaviorBuilder(this, node, conditions);
                behaviorBuilders.put(behavior.getName(), behavior);
            }
        }
    }

    public void validate() throws ConfigurationException {
        for (final ActionBuilder builder : actionBuilders.values()) {
            builder.validate();
        }
        for (final BehaviorBuilder builder : behaviorBuilders.values()) {
            builder.validate();
        }
    }

    public void readDependencies(ResourceBundle schema) {
        dependencies.clear();
        for (final ActionBuilder builder : actionBuilders.values()) {
            readDependenciesRecurse(builder, dependencies, schema);
        }
    }

    private void readDependenciesRecurse(IActionBuilder action, Collection<String> dependencies, ResourceBundle schema) {
        Map<String, String> params = action.getParameters();
        if (params.containsKey(schema.getString("BornMascot"))) {
            String dependency = params.get(schema.getString("BornMascot"));
            if (!dependency.isEmpty() && !dependencies.contains(dependency)) {
                dependencies.add(dependency);
            }
        }
        if (params.containsKey(schema.getString("TransformMascot"))) {
            String dependency = params.get(schema.getString("TransformMascot"));
            if (!dependency.isEmpty() && !dependencies.contains(dependency)) {
                dependencies.add(dependency);
            }
        }
        if (action instanceof ActionBuilder builder) {
            List<IActionBuilder> childActions = builder.getChildActionBuilders();
            if (!childActions.isEmpty()) {
                for (IActionBuilder childAction : childActions) {
                    readDependenciesRecurse(childAction, dependencies, schema);
                }
            }
        }
    }

    public Action buildAction(final String name, final Map<String, String> params) throws ActionInstantiationException {
        final ActionBuilder builder = actionBuilders.get(name);
        if (builder == null) {
            throw new ActionInstantiationException(String.format(Main.getInstance().getLanguageBundle().getString(
                    "NoCorrespondingActionFoundErrorMessage"), name));
        }

        return builder.buildAction(params);
    }

    public Behavior buildNextBehavior(final String previousName, final Mascot mascot) throws BehaviorInstantiationException {
        final VariableMap context = new VariableMap();
        if (!constants.isEmpty()) {
            context.putAll(constants);
        }
        context.put("mascot", mascot);

        final List<IBehaviorBuilder> candidates = new ArrayList<>();
        final List<Double> weights = new ArrayList<>();
        double totalFrequency = 0.0;

        final BehaviorBuilder prevBehaviorBuilder = previousName != null ? behaviorBuilders.get(previousName) : null;

        if (prevBehaviorBuilder == null || prevBehaviorBuilder.isNextAdditive()) {
            for (final BehaviorBuilder behaviorBuilder : behaviorBuilders.values()) {
                try {
                    if (behaviorBuilder.isEffective(context) && isBehaviorEnabled(behaviorBuilder, mascot)) {
                        double w = com.group_finity.mascot.NeuroExtras.weight(
                                behaviorBuilder.getName(), behaviorBuilder.getFrequency(), previousName, mascot);
                        candidates.add(behaviorBuilder);
                        weights.add(w);
                        totalFrequency += w;
                    }
                } catch (final VariableException e) {
                    log.warn("Failed to evaluate condition for behavior: {}", behaviorBuilder, e);
                }
            }
        }

        if (prevBehaviorBuilder != null && !prevBehaviorBuilder.getNextBehaviorBuilders().isEmpty()) {
            for (final BehaviorRef behaviorRef : prevBehaviorBuilder.getNextBehaviorBuilders()) {
                try {
                    if (behaviorRef.isEffective(context) && isBehaviorEnabled(behaviorRef.getName(), mascot)) {
                        double w = com.group_finity.mascot.NeuroExtras.weight(
                                behaviorRef.getName(), behaviorRef.getFrequency(), previousName, mascot);
                        candidates.add(behaviorRef);
                        weights.add(w);
                        totalFrequency += w;
                    }
                } catch (final VariableException e) {
                    log.warn("Failed to evaluate condition for behavior: {}", behaviorRef, e);
                }
            }
        }

        if (totalFrequency > 0.0) {
            double random = Math.random() * totalFrequency;
            IBehaviorBuilder last = null;
            for (int i = 0; i < candidates.size(); i++) {
                double w = weights.get(i);
                if (w <= 0.0) {
                    continue;
                }
                last = candidates.get(i);
                random -= w;
                if (random < 0.0) {
                    return last.buildBehavior();
                }
            }
            if (last != null) {
                return last.buildBehavior();
            }
        }

        Area area = !com.group_finity.mascot.neuro.Screens.fixed() && Main.getInstance().getSettings().multiscreen
                ? mascot.getEnvironment().getScreen() : mascot.getEnvironment().getWorkArea();
        mascot.setAnchor(new Point((int) (Math.random() * (area.getWidth() - 2)) + area.getLeft() + 1, area.getTop() - 256));
        return buildBehavior(schema.getString(UserBehavior.BEHAVIORNAME_FALL));
    }

    /** First Condition of a behavior (including enclosing Condition blocks) that is false for this mascot, or null. */
    public String failedCondition(String name, Mascot mascot) {
        try {
            BehaviorBuilder b = behaviorBuilders.get(name);
            if (b == null) {
                return null;
            }
            VariableMap context = new VariableMap();
            if (!constants.isEmpty()) {
                context.putAll(constants);
            }
            context.put("mascot", mascot);
            java.lang.reflect.Field f = BehaviorBuilder.class.getDeclaredField("conditions");
            f.setAccessible(true);
            for (Object o : (List<?>) f.get(b)) {
                String c = (String) o;
                if (c == null || c.trim().isEmpty()) {
                    continue;
                }
                Object v = Variable.parse(c).get(context);
                if (v instanceof Boolean && !((Boolean) v)) {
                    return c;
                }
            }
        } catch (Throwable ignored) {
            return null;
        }
        return null;
    }

    public Behavior buildBehavior(final String name, final Mascot mascot) throws BehaviorInstantiationException {
        if (behaviorBuilders.containsKey(name)) {
            if (isBehaviorEnabled(name, mascot)) {
                return behaviorBuilders.get(name).buildBehavior();
            } else {
                Area area = !com.group_finity.mascot.neuro.Screens.fixed() && Main.getInstance().getSettings().multiscreen
                        ? mascot.getEnvironment().getScreen() : mascot.getEnvironment().getWorkArea();
                mascot.setAnchor(new Point((int) (Math.random() * (area.getWidth() - 2)) + area.getLeft() + 1, area.getTop() - 256));
                return buildBehavior(schema.getString(UserBehavior.BEHAVIORNAME_FALL));
            }
        } else {
            throw new BehaviorInstantiationException(String.format(Main.getInstance().getLanguageBundle().getString(
                    "NoBehaviourFoundErrorMessage"), name), name);
        }
    }

    public Behavior buildBehavior(final String name) throws BehaviorInstantiationException {
        if (behaviorBuilders.containsKey(name)) {
            return behaviorBuilders.get(name).buildBehavior();
        } else {
            throw new BehaviorInstantiationException(String.format(Main.getInstance().getLanguageBundle().getString(
                    "NoBehaviourFoundErrorMessage"), name), name);
        }
    }

    public boolean isBehaviorEnabled(final BehaviorBuilder builder, final Mascot mascot) {
        if (builder.isToggleable() && Main.getInstance().getSettings().disabledBehaviors.containsKey(mascot.getImageSet())) {
            return !Main.getInstance().getSettings().disabledBehaviors.get(mascot.getImageSet()).contains(builder.getName());
        }
        return true;
    }

    public boolean isBehaviorEnabled(final String name, final Mascot mascot) {
        if (behaviorBuilders.containsKey(name)) {
            return isBehaviorEnabled(behaviorBuilders.get(name), mascot);
        } else {
            return false;
        }
    }

    public boolean isBehaviorHidden(final String name) {
        if (behaviorBuilders.containsKey(name)) {
            return behaviorBuilders.get(name).isHidden();
        } else {
            return false;
        }
    }

    public boolean isBehaviorToggleable(final String name) {
        if (behaviorBuilders.containsKey(name)) {
            return behaviorBuilders.get(name).isToggleable();
        } else {
            return false;
        }
    }

    Map<String, ActionBuilder> getActionBuilders() {
        return actionBuilders;
    }

    Map<String, BehaviorBuilder> getBehaviorBuilders() {
        return behaviorBuilders;
    }

    public Set<String> getBehaviorNames() {
        return behaviorBuilders.keySet();
    }

    public String getDisplayName() {
        return displayName;
    }

    public Path getPreviewImagePath() {
        return previewImagePath;
    }

    public Path getSplashImagePath() {
        return splashImagePath;
    }

    public Map<Contributor.Type, Contributor> getContributors() {
        return contributors;
    }

    public Collection<String> getDependencies() {
        return dependencies;
    }

    public ResourceBundle getSchema() {
        return schema;
    }
}
