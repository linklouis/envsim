package edu.msoe.envsim.utilities.apputils.ui.game;

import edu.msoe.envsim.entities.Agent;
import edu.msoe.envsim.utilities.apputils.AppSettings;
import edu.msoe.envsim.utilities.apputils.UnitSystem;
import edu.msoe.envsim.utilities.apputils.ui.common.CollapsibleSection;
import edu.msoe.envsim.utilities.apputils.ui.common.TimeSeriesChart.SeriesStyle;
import edu.msoe.envsim.utilities.apputils.stats.StatsRecorder;
import edu.msoe.envsim.utilities.apputils.stats.StatsSample;
import edu.msoe.envsim.utilities.apputils.ui.common.TimeSeriesChart;
import edu.msoe.envsim.utilities.apputils.ui.menu.MainMenuPane;
import javafx.animation.Animation;
import javafx.animation.KeyFrame;
import javafx.animation.Timeline;
import javafx.geometry.Insets;
import javafx.geometry.Pos;
import javafx.scene.Node;
import javafx.scene.control.Button;
import javafx.scene.control.Label;
import javafx.scene.control.ScrollPane;
import javafx.scene.control.Tooltip;
import javafx.scene.layout.ColumnConstraints;
import javafx.scene.layout.GridPane;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.scene.layout.StackPane;
import javafx.scene.layout.VBox;
import javafx.scene.paint.Color;
import javafx.util.Duration;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.function.Consumer;
import java.util.function.ToDoubleFunction;

import static edu.msoe.envsim.utilities.apputils.ui.common.UiControls.createMediumButton;

/**
 * The stats screen: an overlay (like {@link MainMenuPane}) with the current state of the world at the top and
 * charts of how the run has gone below.
 * <p>
 * The simulation keeps running underneath, and the screen updates as new samples come in. The cards for the
 * oldest, earliest and latest agents can take the player straight to that agent.
 * </p>
 */
public class StatsPane extends StackPane {
    private static final double REFRESH_INTERVAL_MILLIS = 500;
    /** Cards share the row's width evenly, but never get narrower than this. A row that can't fit them all wraps. */
    private static final double MIN_CARD_WIDTH = 125;
    private static final double CARD_GAP = 10;
    private static final String CARD_STYLE = "-fx-background-color: rgba(45, 45, 45, 0.9); -fx-border-color: #555; "
            + "-fx-background-radius: 8; -fx-border-radius: 8; -fx-padding: 10;";

    private static final Color POPULATION_COLOR = Color.web("#88c0d0");
    private static final Color SIZE_COLOR = Color.web("#88c0d0");   // TODO: Should this be something else?
    /** Yellow and dashed is only for the difficulty values the controller controls, so nothing else uses this color. */
    private static final Color DIFFICULTY_COLOR = Color.web("#ebcb8b");
    private static final Color EARLIEST_GENERATION_COLOR = Color.web("#81a1c1");
    private static final Color AVERAGE_GENERATION_COLOR = Color.web("#a3be8c");
    private static final Color LATEST_GENERATION_COLOR = Color.web("#b48ead");
    private static final Color BIRTH_COLOR = Color.web("#a3be8c");
    private static final Color DEATH_COLOR = Color.web("#bf616a");
    private static final Color PREDATION_COLOR = Color.web("#d08770");
    private static final Color SPECIES_COLOR = Color.web("#b48ead");
    private static final Color LARGEST_SPECIES_COLOR = Color.web("#5e81ac");
    private static final Color GENETIC_SPREAD_COLOR = Color.web("#8fbcbb");
    private static final Color OLDEST_AGE_COLOR = Color.web("#d08770");
    private static final Color AVERAGE_AGE_COLOR = Color.web("#88c0d0");
    private static final Color AGE_AT_DEATH_COLOR = Color.web("#bf616a");
    private static final Color FOOD_COLOR = Color.web("#8fbf6a");
    private static final Color SWIM_SKILL_COLOR = Color.web("#5e81ac");
    private static final Color IN_WATER_COLOR = Color.web("#8fbcbb");

    private final StackPane gamePane;
    private final StatsRecorder statsRecorder;

    private final Label tickLabel = new Label();
    private final StatCard populationCard;
    private final StatCard sizeCard;
    private final StatCard earliestGenerationCard;
    private final StatCard latestGenerationCard;
    private final StatCard oldestAgentCard;
    private final StatCard speciesCard;
    private final StatCard genomeSpaceCard;

    private final TimeSeriesChart populationChart;
    private final TimeSeriesChart sizeChart;
    private final TimeSeriesChart visionRadiusChart;
    private final TimeSeriesChart fovChart;
    private final TimeSeriesChart foodDistributionChart;
    private final TimeSeriesChart swimSkillChart;
    private final TimeSeriesChart attackAndDefenseChart;
    private final TimeSeriesChart generationChart;
    private final TimeSeriesChart birthsAndDeathsChart;
    private final TimeSeriesChart predationChart;
    private final TimeSeriesChart diversityChart;
    private final TimeSeriesChart genomeSpaceChart;
    private final TimeSeriesChart ageChart;
    private final TimeSeriesChart foodChart;
    /** Every chart with its name and what its Log button starts as, so the choices can be read again when the screen opens. */
    private final List<ChartChoices> chartChoices = new ArrayList<>();

    private record ChartChoices(@NotNull String name, @NotNull TimeSeriesChart chart, boolean logarithmicByDefault) {
    }

    private final Timeline refreshTimeline;
    /**
     * The list of samples the charts were last given, to tell whether there is anything new to draw.
     */
    private @Nullable List<StatsSample> samplesLastDrawn = null;

    /**
     * A headline number with a short description under it, and optionally a button to go to the agent it is about.
     */
    private static final class StatCard {
        private static final String NO_VALUE = "—";

        private final VBox node;
        private final Label valueLabel = new Label(NO_VALUE);
        private final Label detailLabel = new Label();
        private final @Nullable Button goToButton;
        private @Nullable Agent targetAgent = null;

        /**
         * @param onGoToAgent Called when the button is pressed, if this card has one. {@code null} for a card without a button.
         */
        private StatCard(@NotNull String caption, @Nullable Consumer<Agent> onGoToAgent) {
            Label captionLabel = new Label(caption);
            captionLabel.getStyleClass().add("telemetry-category-label");
            // A narrow card puts long captions like EARLIEST GENERATION on two lines instead of cutting them off
            captionLabel.setWrapText(true);

            valueLabel.getStyleClass().add("title-label");
            valueLabel.setStyle("-fx-font-size: 20px;");

            detailLabel.getStyleClass().add("caption-label");
            detailLabel.setStyle("-fx-font-size: 11px;");
            detailLabel.setWrapText(true);

            node = new VBox(4, captionLabel, valueLabel, detailLabel);
            node.setStyle(CARD_STYLE);

            if (onGoToAgent != null) {
                goToButton = new Button("Go to agent");
                goToButton.getStyleClass().add("sim-button");
                goToButton.setFocusTraversable(false);
                goToButton.setStyle("-fx-font-size: 10px; -fx-padding: 2 8;");
                goToButton.setDisable(true);
                goToButton.setOnAction(_ -> {
                    // The agent may have died since the card was last updated
                    if (targetAgent != null && targetAgent.isAlive()) {
                        onGoToAgent.accept(targetAgent);
                    }
                });
                node.getChildren().add(goToButton);
            } else {
                goToButton = null;
            }
        }

        private @NotNull VBox node() {
            return node;
        }

        private void show(@NotNull String value, @NotNull String detail, @Nullable Agent agent) {
            valueLabel.setText(value);
            detailLabel.setText(detail);
            targetAgent = agent;
            if (goToButton != null) {
                goToButton.setDisable(agent == null || !agent.isAlive());
            }
        }

        private void clear() {
            show(NO_VALUE, "", null);
        }
    }

    /**
     * @param gamePane      The pane this screen covers while it is open
     * @param statsRecorder Where the history comes from
     * @param onGoToAgent   Called with an agent when the player asks to go to it. The screen doesn't close itself,
     *                      so the callback decides what happens to it.
     */
    public StatsPane(@NotNull StackPane gamePane, @NotNull StatsRecorder statsRecorder, @NotNull Consumer<Agent> onGoToAgent) {
        this.gamePane = gamePane;
        this.statsRecorder = statsRecorder;

        getStyleClass().add("dialog-backdrop");
        setAlignment(Pos.CENTER);
        setMaxWidth(Double.MAX_VALUE);
        setMaxHeight(Double.MAX_VALUE);

        // ---- Header ----
        Label titleLabel = new Label("Statistics");
        titleLabel.getStyleClass().add("title-label");
        titleLabel.setStyle("-fx-font-size: 18px;");
        tickLabel.getStyleClass().add("telemetry-category-label");
        HBox headerSpacer = new HBox();
        HBox.setHgrow(headerSpacer, Priority.ALWAYS);
        Button closeButton = createMediumButton("Close", this::close);
        HBox headerRow = new HBox(12, titleLabel, headerSpacer, tickLabel, closeButton);
        headerRow.setAlignment(Pos.CENTER_LEFT);

        // ---- Cards ----
        populationCard = new StatCard("POPULATION", null);
        sizeCard = new StatCard("AVERAGE RADIUS", null);
        earliestGenerationCard = new StatCard("EARLIEST GENERATION", onGoToAgent);
        latestGenerationCard = new StatCard("LATEST GENERATION", onGoToAgent);
        oldestAgentCard = new StatCard("OLDEST AGENT", onGoToAgent);
        speciesCard = new StatCard("SPECIES", null);
        Tooltip.install(speciesCard.node(), new Tooltip("Species are counted with the same rule agents use to decide who they "
                + "can hunt, on a random sample of up to " + StatsRecorder.SPECIES_SAMPLE_SIZE + " agents."));
        genomeSpaceCard = new StatCard("GENOME SPACE USED", null);
        Tooltip.install(genomeSpaceCard.node(), new Tooltip("How spread out the agents' brains are, compared to the most "
                + "they could be. 0% means every agent has the same brain. Measured on the same sample of agents as the species count.\n\n"
                + "The spread is how far apart two random agents typically are, brain and body together, measured the same way the "
                + "species check measures them, in species limits. Above 1x, two random agents are usually different species."));

        GridPane cardsRow = new GridPane();
        cardsRow.setHgap(CARD_GAP);
        cardsRow.setVgap(CARD_GAP);
        // The charts want more height than there is, and without this the cards would shrink to make room, cutting off their text
        cardsRow.setMinHeight(USE_PREF_SIZE);
        cardsRow.getChildren().addAll(populationCard.node(), sizeCard.node(), earliestGenerationCard.node(), latestGenerationCard.node(),
                oldestAgentCard.node(), speciesCard.node(), genomeSpaceCard.node());
        for (Node card : cardsRow.getChildren()) {
            // Cards stretch to fill their cell, so the cards on a line are all as tall as the tallest
            ((Region) card).setMaxWidth(Double.MAX_VALUE);
            ((Region) card).setMaxHeight(Double.MAX_VALUE);
        }
        cardsRow.widthProperty().addListener((_, _, rowWidth) -> fitCardsToRow(cardsRow, rowWidth.doubleValue()));

        // ---- Charts ----
        populationChart = new TimeSeriesChart(List.of(
                new SeriesStyle("Population", POPULATION_COLOR, false),
                new SeriesStyle("Difficulty", DIFFICULTY_COLOR, true, "%")));
        sizeChart = new TimeSeriesChart(List.of(
                new SeriesStyle("Radius", SIZE_COLOR, false),
//                new SeriesStyle("Difficulty", DIFFICULTY_COLOR, true, "%"),
                new SeriesStyle("Size Difficulty", DIFFICULTY_COLOR, true, "%")));
        visionRadiusChart = new TimeSeriesChart(List.of(
                new SeriesStyle("Vision radius", SIZE_COLOR, false), // TODO: Different Color?
                new SeriesStyle("Difficulty", DIFFICULTY_COLOR, true, "%")));
        fovChart = new TimeSeriesChart(List.of(
                new SeriesStyle("FOV", SIZE_COLOR, false, "°"), // TODO: Different Color?
                new SeriesStyle("Difficulty", DIFFICULTY_COLOR, true, "%")));
        foodDistributionChart = new TimeSeriesChart(List.of(
                new SeriesStyle("Concentration", SIZE_COLOR, false), // TODO: Different Color?
                new SeriesStyle("Difficulty", DIFFICULTY_COLOR, true, "%")));
        swimSkillChart = new TimeSeriesChart(List.of(
                new SeriesStyle("Swim skill", SWIM_SKILL_COLOR, false, "%"),
                new SeriesStyle("In water", IN_WATER_COLOR, true, "%")));
        attackAndDefenseChart = new TimeSeriesChart(List.of(
                new SeriesStyle("Attack", EARLIEST_GENERATION_COLOR, false),    // TODO: Different Color?
                new SeriesStyle("Defense", AVERAGE_GENERATION_COLOR, true)));   // TODO: Different Color?
        generationChart = new TimeSeriesChart(List.of(
                new SeriesStyle("Earliest", EARLIEST_GENERATION_COLOR, false),
                new SeriesStyle("Average", AVERAGE_GENERATION_COLOR, false),
                new SeriesStyle("Latest", LATEST_GENERATION_COLOR, false)));
        ageChart = new TimeSeriesChart(List.of(
                new SeriesStyle("Oldest alive", OLDEST_AGE_COLOR, true),
                new SeriesStyle("Average alive", AVERAGE_AGE_COLOR, false),
                new SeriesStyle("Average at death", AGE_AT_DEATH_COLOR, false)));
        birthsAndDeathsChart = new TimeSeriesChart(List.of(
                new SeriesStyle("Births", BIRTH_COLOR, false),
                new SeriesStyle("Deaths", DEATH_COLOR, false),
                new SeriesStyle("Population", POPULATION_COLOR, true)), true);
        predationChart = new TimeSeriesChart(List.of(
                new SeriesStyle("Predations", PREDATION_COLOR, false),
                new SeriesStyle("Population", POPULATION_COLOR, true)), true);
        diversityChart = new TimeSeriesChart(List.of(
                new SeriesStyle("Species", SPECIES_COLOR, false),
                new SeriesStyle("Largest species' share", LARGEST_SPECIES_COLOR, true, "%")), true);
        genomeSpaceChart = new TimeSeriesChart(List.of(
                new SeriesStyle("Genome space used", GENETIC_SPREAD_COLOR, false, "%"),
                new SeriesStyle("Spread (species limits)", SPECIES_COLOR, true, "x")));
        foodChart = new TimeSeriesChart(List.of(
                new SeriesStyle("Plants", FOOD_COLOR, false),
                new SeriesStyle("Population", POPULATION_COLOR, true)));

        // Related charts share a bigger dropdown. The charts inside it sit two to a row, and a chart that is folded away
        // gives its room to the one beside it.
        VBox categories = new VBox(14,
                createCategory("POPULATION",
                        createChartSection("POPULATION", populationChart),
                        createChartSection("BIRTHS AND DEATHS (PER 1,000 TICKS)", birthsAndDeathsChart),
                        createChartSection("AGES (TICKS)", ageChart),
                        createChartSection("FOOD", foodChart)),
                createCategory("TRAITS",
                        createChartSection("SIZE", sizeChart),
                        createChartSection("VISION RADIUS", visionRadiusChart),
                        createChartSection("FOV", fovChart),
                        createChartSection("FOOD PREFERENCE CONCENTRATION", foodDistributionChart),
                        createChartSection("SWIM SKILL", swimSkillChart)),
                createCategory("COMBAT",
                        createChartSection("COMBAT STATS", attackAndDefenseChart),
                        createChartSection("PREDATIONS (PER 1,000 TICKS)", predationChart)),
                createCategory("EVOLUTION",
                        createChartSection("GENERATIONS", generationChart),
                        createChartSection("GENETIC DIVERSITY", diversityChart),
                        createChartSection("GENOME SPACE", genomeSpaceChart)));

        ScrollPane chartScrollPane = new ScrollPane(categories);
        chartScrollPane.getStyleClass().add("transparent-scroll-pane");
        chartScrollPane.setFitToWidth(true);
        chartScrollPane.setHbarPolicy(ScrollPane.ScrollBarPolicy.NEVER);
        VBox.setVgrow(chartScrollPane, Priority.ALWAYS);

        // ---- Dialog ----
        VBox dialog = new VBox(14, headerRow, cardsRow, chartScrollPane);
        dialog.setPadding(new Insets(25));
        dialog.getStyleClass().add("panel");
        dialog.setStyle("-fx-background-color: rgba(25, 25, 25, 0.95);");
        dialog.prefWidthProperty().bind(gamePane.widthProperty().multiply(0.92));
        dialog.prefHeightProperty().bind(gamePane.heightProperty().multiply(0.88));
        dialog.setMaxWidth(1500);
        dialog.setMaxHeight(850);
        dialog.setAlignment(Pos.TOP_CENTER);
        getChildren().add(dialog);

        setOnMouseClicked(event -> {
            if (event.getTarget() == this) {
                close();
            }
        });

        refreshTimeline = new Timeline(new KeyFrame(Duration.millis(REFRESH_INTERVAL_MILLIS), _ -> refreshDisplays()));
        refreshTimeline.setCycleCount(Animation.INDEFINITE);

        // Ages, sizes and vision are shown in the app-wide unit system
        AppSettings.unitSystemProperty().addListener((_, _, _) -> {
            samplesLastDrawn = null;   // The charts have to be drawn again even if there are no new samples
            if (isShowing()) refreshDisplays();
        });
    }


    /*
     * Opening and closing:
     */

    /**
     * Shows the screen on top of the game. The simulation keeps running.
     */
    public void open() {
        if (isShowing()) return;

        // The Settings page can have changed or reset what the charts show
        for (ChartChoices choices : chartChoices) {
            choices.chart().setLogarithmic(AppSettings.isChartLogarithmic(choices.name(), choices.logarithmicByDefault()));
            choices.chart().setShowRanges(AppSettings.isChartRangeShown(choices.name()));
        }
        refreshDisplays();
        gamePane.getChildren().add(this);
        refreshTimeline.play();
    }

    public void close() {
        refreshTimeline.stop();
        gamePane.getChildren().remove(this);
    }

    public boolean isShowing() {
        return getParent() != null;
    }


    /*
     * Updating what is shown:
     */

    private void refreshDisplays() {
        List<StatsSample> samples = statsRecorder.getSamples();
        updateCards(statsRecorder.getLatestCensus(), samples);

        if (samples != samplesLastDrawn) {
            samplesLastDrawn = samples;
            updateCharts(samples);
        }
    }

    private void updateCards(@Nullable StatsRecorder.Census census, @NotNull List<StatsSample> samples) {
        if (census == null || samples.isEmpty()) {
            tickLabel.setText("");
            populationCard.clear();
            sizeCard.clear();
            earliestGenerationCard.clear();
            latestGenerationCard.clear();
            oldestAgentCard.clear();
            speciesCard.clear();
            genomeSpaceCard.clear();
            return;
        }

        StatsSample current = census.sample();
        tickLabel.setText("Tick " + UnitSystem.formatWholeNumber(current.tick()));

        populationCard.show(formatRounded(current.population()), describeTurnover(samples.getLast()), null);
        sizeCard.show(AppSettings.getUnitSystem().formatLength(current.averageSize()),
                "Half the average agent's width", null);
        earliestGenerationCard.show("Gen " + formatRounded(current.earliestGeneration()),
                "The oldest line still alive", census.earliestGenerationAgent());
        latestGenerationCard.show("Gen " + formatRounded(current.latestGeneration()),
                "The most evolved agent", census.latestGenerationAgent());

        Agent oldestAgent = census.oldestAgent();
        String oldestAgentDetail = (oldestAgent != null) ? "Generation " + UnitSystem.formatWholeNumber(oldestAgent.getGeneration()) : "";
        oldestAgentCard.show(AppSettings.getUnitSystem().formatDuration(current.oldestAge()), oldestAgentDetail, oldestAgent);

        speciesCard.show(formatRounded(current.speciesCount()),
                String.format(Locale.US, "The largest has %.0f%% of agents", current.largestSpeciesShare() * 100.0), null);

        if (Double.isNaN(current.genomeSpaceUsedShare())) {
            genomeSpaceCard.clear();
        } else {
            genomeSpaceCard.show(String.format(Locale.US, "%.0f%%", current.genomeSpaceUsedShare() * 100.0),
                    String.format(Locale.US, "Two agents are usually %.2fx the species limit apart", current.geneticSpread()), null);
        }
    }

    private static @NotNull String describeTurnover(@NotNull StatsSample sample) {
        double turnover = sample.turnoverPercentPerThousandTicks();
        if (Double.isNaN(turnover)) {
            return "Turnover not measured yet";
        }
        return UnitSystem.formatNumber(turnover) + "% die every 1,000 ticks";
    }

    private void updateCharts(@NotNull List<StatsSample> samples) {
        double[] ticks = extract(samples, StatsSample::tick);
        double[] population = extract(samples, StatsSample::population);

        populationChart.setData(ticks, population, extract(samples, sample -> sample.difficulty() * 100.0));
        // The simulation's lengths are in pixels, and its angles in radians
        UnitSystem unitSystem = AppSettings.getUnitSystem();
        sizeChart.setUnitSuffix(0, " " + unitSystem.lengthUnit());
        sizeChart.setData(ticks,
                extract(samples, sample -> unitSystem.convertLength(sample.averageSize())),
//                extract(samples, sample -> sample.difficulty() * 100.0),
                extract(samples, sample -> sample.sizeDifficulty() * 100.0));
        setRanges(sizeChart, 0, samples, sample -> sample.sizeRange().convertedBy(unitSystem::convertLength));
        visionRadiusChart.setUnitSuffix(0, " " + unitSystem.lengthUnit());
        visionRadiusChart.setData(ticks,
                extract(samples, sample -> unitSystem.convertLength(sample.averageVisionRadius())),
                extract(samples, sample -> sample.difficulty() * 100.0));
        setRanges(visionRadiusChart, 0, samples, sample -> sample.visionRadiusRange().convertedBy(unitSystem::convertLength));
        fovChart.setData(ticks,
                extract(samples, sample -> Math.toDegrees(sample.averageFOV())),
                extract(samples, sample -> sample.difficulty() * 100.0));
        setRanges(fovChart, 0, samples, sample -> sample.fovRange().convertedBy(Math::toDegrees));
        foodDistributionChart.setData(ticks,
                extract(samples, StatsSample::averageFoodPrefConcentration),
                extract(samples, sample -> sample.difficulty() * 100.0));
        setRanges(foodDistributionChart, 0, samples, StatsSample::foodPrefConcentrationRange);
        swimSkillChart.setData(ticks,
                extract(samples, sample -> sample.averageSwimSkill() * 100.0),
                extract(samples, sample -> sample.inLiquidShare() * 100.0));
        setRanges(swimSkillChart, 0, samples, sample -> new StatsSample.ValueRange(
                sample.swimSkillRange().minimum() * 100.0, sample.swimSkillRange().maximum() * 100.0));
        attackAndDefenseChart.setData(ticks,
                extract(samples, StatsSample::averageAttack),
                extract(samples, StatsSample::averageDefense));
        setRanges(attackAndDefenseChart, 0, samples, StatsSample::attackRange);
        setRanges(attackAndDefenseChart, 1, samples, StatsSample::defenseRange);
        generationChart.setData(ticks,
                extract(samples, StatsSample::earliestGeneration),
                extract(samples, StatsSample::averageGeneration),
                extract(samples, StatsSample::latestGeneration));
        birthsAndDeathsChart.setData(ticks,
                extract(samples, StatsSample::birthsPerThousandTicks),
                extract(samples, StatsSample::deathsPerThousandTicks),
                population);
        predationChart.setData(ticks, extract(samples, StatsSample::predationsPerThousandTicks), population);
        diversityChart.setData(ticks,
                extract(samples, StatsSample::speciesCount),
                extract(samples, sample -> sample.largestSpeciesShare() * 100.0));
        genomeSpaceChart.setData(ticks,
                extract(samples, sample -> sample.genomeSpaceUsedShare() * 100.0),
                extract(samples, StatsSample::geneticSpread));
        ageChart.setData(ticks,
                extract(samples, StatsSample::oldestAge),
                extract(samples, StatsSample::averageAge),
                extract(samples, StatsSample::averageLifespanAtDeath));
        foodChart.setData(ticks, extract(samples, StatsSample::foodCount), population);
    }

    /**
     * Gives one of {@code chart}'s series the smallest and largest value of something at each sample, for its Range button.
     */
    private static void setRanges(@NotNull TimeSeriesChart chart, int seriesIndex, @NotNull List<StatsSample> samples,
                                  @NotNull java.util.function.Function<StatsSample, StatsSample.ValueRange> rangeGetter) {
        chart.setRanges(seriesIndex,
                extract(samples, sample -> rangeGetter.apply(sample).minimum()),
                extract(samples, sample -> rangeGetter.apply(sample).maximum()));
    }

    private static double @NotNull [] extract(@NotNull List<StatsSample> samples, @NotNull ToDoubleFunction<StatsSample> valueGetter) {
        double[] values = new double[samples.size()];
        for (int sampleIndex = 0; sampleIndex < values.length; sampleIndex++) {
            values[sampleIndex] = valueGetter.applyAsDouble(samples.get(sampleIndex));
        }
        return values;
    }

    private static @NotNull String formatRounded(double value) {
        return UnitSystem.formatWholeNumber(Math.round(value));
    }


    /*
     * Building blocks:
     */

    /**
     * Lays the cards out in lines of equal columns, with as many on each line as fit at {@link #MIN_CARD_WIDTH} or wider.
     * Each card's text wraps to the width of its column, and the line is as tall as its tallest card, so no words are cut off.
     */
    private static void fitCardsToRow(@NotNull GridPane cardsRow, double rowWidth) {
        int cardCount = cardsRow.getChildren().size();
        if (cardCount == 0 || rowWidth <= 0) return;

        int cardsPerLine = (int) Math.floor((rowWidth + CARD_GAP) / (MIN_CARD_WIDTH + CARD_GAP));
        cardsPerLine = Math.clamp(cardsPerLine, 1, cardCount);
        if (cardsRow.getColumnConstraints().size() == cardsPerLine) return;

        cardsRow.getColumnConstraints().clear();
        for (int column = 0; column < cardsPerLine; column++) {
            ColumnConstraints constraints = new ColumnConstraints();
            constraints.setPercentWidth(100.0 / cardsPerLine);
            cardsRow.getColumnConstraints().add(constraints);
        }
        for (int cardIndex = 0; cardIndex < cardCount; cardIndex++) {
            GridPane.setConstraints(cardsRow.getChildren().get(cardIndex), cardIndex % cardsPerLine, cardIndex / cardsPerLine);
        }
    }

    /**
     * A big dropdown holding charts, two to a row. A chart that is folded away shrinks to its header, so the chart
     * beside it can have the whole row.
     */
    private @NotNull CollapsibleSection createCategory(@NotNull String title, @NotNull CollapsibleSection... chartSections) {
        VBox rows = new VBox(12);
        for (int sectionIndex = 0; sectionIndex < chartSections.length; sectionIndex += 2) {
            HBox row = new HBox(12);
            row.setAlignment(Pos.TOP_LEFT);
            row.setFillHeight(false);
            row.getChildren().add(chartSections[sectionIndex]);
            if (sectionIndex + 1 < chartSections.length) {
                row.getChildren().add(chartSections[sectionIndex + 1]);
            }
            rows.getChildren().add(row);
        }

        CollapsibleSection category = new CollapsibleSection(title, true, rows);
        category.makeLarge();
        category.setMaxWidth(Double.MAX_VALUE);
        return category;
    }

    private @NotNull CollapsibleSection createChartSection(@NotNull String title, @NotNull TimeSeriesChart chart) {
        // The section's title doubles as the chart's name in the settings file, so the Log and Range choices are remembered between launches
        boolean logarithmicByDefault = chart.isLogarithmic();
        chart.setLogarithmic(AppSettings.isChartLogarithmic(title, logarithmicByDefault));
        chart.setOnLogarithmicToggled(logarithmic -> AppSettings.setChartLogarithmic(title, logarithmic));
        chart.setShowRanges(AppSettings.isChartRangeShown(title));
        chart.setOnRangesToggled(shown -> AppSettings.setChartRangeShown(title, shown));
        chartChoices.add(new ChartChoices(title, chart, logarithmicByDefault));

        CollapsibleSection section = new CollapsibleSection(title, true, chart);
        section.setMaxWidth(Double.MAX_VALUE);
        return section;
    }
}