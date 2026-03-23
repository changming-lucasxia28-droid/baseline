package com.baseline.ingest;

import com.baseline.gdelt.GdeltTopicsService;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.datatype.jsr310.JavaTimeModule;
import javafx.application.Application;
import javafx.application.Platform;
import javafx.concurrent.Task;
import javafx.scene.canvas.Canvas;
import javafx.scene.canvas.GraphicsContext;
import javafx.geometry.Insets;
import javafx.geometry.Pos;
import javafx.scene.Scene;
import javafx.scene.control.*;
import javafx.scene.control.OverrunStyle;
import javafx.scene.image.Image;
import javafx.scene.image.ImageView;
import javafx.scene.layout.*;
import javafx.scene.input.ScrollEvent;
import javafx.scene.paint.Color;
import javafx.scene.text.TextFlow;
import javafx.stage.Stage;

import java.io.BufferedReader;
import java.io.ByteArrayInputStream;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.util.*;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.stream.Collectors;

public class AnalysisBrowserApp extends Application {
    private static final ObjectMapper MAPPER = new ObjectMapper().registerModule(new JavaTimeModule());
    private static final HttpClient HTTP = HttpClient.newBuilder()
            .followRedirects(HttpClient.Redirect.NORMAL)
            .connectTimeout(Duration.ofSeconds(12))
            .build();

    private final List<ArticleAnalysis> allItems = new ArrayList<>();
    private final Map<String, String> imageByUrl = new HashMap<>();
    private final Map<String, String> resolvedImageByArticleUrl = new HashMap<>();
    private final Map<String, OutletArticle> outletMetaByUrl = new HashMap<>();
    private final Map<String, String> sourceDisplayName = new HashMap<>();
    private final Map<String, String> sourceDateUsed = new HashMap<>();
    private final ListView<ArticleAnalysis> listView = new ListView<>();

    private final TextField daysBackField = new TextField("1");
    private final TextField searchField = new TextField();
    private final CheckBox bbcBox = new CheckBox("BBC");
    private final CheckBox apBox = new CheckBox("AP");
    private final CheckBox nprBox = new CheckBox("NPR");
    private final CheckBox bloombergBox = new CheckBox("Bloomberg");
    private final CheckBox guardianBox = new CheckBox("Guardian");
    private final CheckBox france24Box = new CheckBox("France24");
    private final CheckBox propublicaBox = new CheckBox("ProPublica");
    private final CheckBox cfrBox = new CheckBox("CFR");
    private final CheckBox ftBox = new CheckBox("FT");

    private final TextField digestTopicField = new TextField();
    private final TextField digestImageField = new TextField();
    private final TextField digestCreditField = new TextField();
    private final VBox digestResultBox = new VBox(8);
    private final TextField gdeltRowsField = new TextField("250000");
    private final VBox gdeltResultBox = new VBox(10);
    private final Label gdeltStatusLabel = new Label("");
    private final Label gdeltHoverLabel = new Label("");
    private Button gdeltRefreshButton;
    private Button gdeltGenerateDigestsButton;
    private ToggleButton digestModeButton;
    private ToggleButton gdeltModeButton;
    private GdeltTopicsService.GdeltTopicsReport lastGdeltReport;

    private final Label detailTitle = new Label("Select an article");
    private final Label detailMeta = new Label("");
    private final FlowPane detailMetaBadges = new FlowPane();
    private final Label detailBias = new Label("");
    private final TextArea detailSummary = new TextArea();
    private final TextArea detailTake = new TextArea();
    private final TextFlow detailTopics = new TextFlow();
    private final Canvas biasReliabilityCanvas = new Canvas(560, 170);
    private final ImageView detailImage = new ImageView();
    private final StackPane detailImageFrame = new StackPane();
    private final Label detailImageMeta = new Label("");
    private ScrollPane detailScroll;
    private final Label statusLabel = new Label("");
    private final Label newsApiStatusLabel = new Label("");
    private final Label systemStatusIcon = new Label("ⓘ");
    private final Tooltip systemStatusTooltip = new Tooltip();
    private final ProgressBar refreshProgressBar = new ProgressBar(0);
    private Button loadButton;
    private Button searchButton;
    private Button refreshButton;
    private final List<String> currentDigestTopics = new ArrayList<>();
    private final Label digestEmailStatusLabel = new Label("");

    private List<String> dates = List.of();
    private String activeQuery = "";
    private String requestedImageUrl = "";
    private ArticleAnalysis activeDetailItem = null;
    private final AtomicBoolean refreshInProgress = new AtomicBoolean(false);
    private volatile LocalDate lastAutoRefreshDate = null;
    private ScheduledExecutorService autoRefreshScheduler;
    private Image gdeltMapImage;

    @Override
    public void start(Stage stage) throws Exception {
        dates = listDates(Path.of("data", "analysis"));
        bbcBox.setSelected(true);
        apBox.setSelected(true);
        nprBox.setSelected(true);
        bloombergBox.setSelected(true);
        guardianBox.setSelected(true);
        france24Box.setSelected(true);
        propublicaBox.setSelected(true);
        cfrBox.setSelected(true);
        ftBox.setSelected(true);
        bbcBox.getStyleClass().add("filter-bbc");
        apBox.getStyleClass().add("filter-ap");
        nprBox.getStyleClass().add("filter-npr");
        bloombergBox.getStyleClass().add("filter-bloomberg");
        guardianBox.getStyleClass().add("filter-guardian");
        france24Box.getStyleClass().add("filter-france24");
        propublicaBox.getStyleClass().add("filter-propublica");
        cfrBox.getStyleClass().add("filter-cfr");
        ftBox.getStyleClass().add("filter-ft");

        loadButton = new Button("Load");
        loadButton.getStyleClass().add("primary-btn");
        loadButton.setOnAction(e -> runDailyRefreshAndLoad(false));
        loadButton.setTooltip(new Tooltip("Refresh latest ingest + analysis, then reload results"));

        searchButton = new Button("Search");
        searchButton.getStyleClass().add("secondary-btn");
        searchButton.setTooltip(new Tooltip("Filter currently loaded results by your search text"));
        searchButton.setOnAction(e -> {
            activeQuery = searchField.getText().trim();
            refreshList();
        });
        refreshButton = new Button("Refresh");
        refreshButton.getStyleClass().add("secondary-btn");
        refreshButton.setTooltip(new Tooltip("Reload results from disk (picks up new analyses)"));
        refreshButton.setOnAction(e -> loadData(true));
        searchField.setOnAction(e -> {
            activeQuery = searchField.getText().trim();
            refreshList();
        });
        searchField.textProperty().addListener((obs, oldValue, newValue) -> {
            activeQuery = newValue == null ? "" : newValue.trim();
            refreshList();
        });
        daysBackField.setOnAction(e -> loadData(true));
        wireFilterListeners();

        MenuButton outletsMenu = new MenuButton("Outlets");
        outletsMenu.getStyleClass().add("secondary-btn");
        outletsMenu.getItems().addAll(
                bindOutletMenuItem("BBC", bbcBox),
                bindOutletMenuItem("AP", apBox),
                bindOutletMenuItem("NPR", nprBox),
                bindOutletMenuItem("Bloomberg", bloombergBox),
                bindOutletMenuItem("Guardian", guardianBox),
                bindOutletMenuItem("France24", france24Box),
                bindOutletMenuItem("ProPublica", propublicaBox),
                bindOutletMenuItem("CFR", cfrBox),
                bindOutletMenuItem("FT", ftBox)
        );

        Region controlsSpacer = new Region();
        HBox.setHgrow(controlsSpacer, Priority.ALWAYS);
        HBox controls = new HBox(10,
                labeled("Days Back", daysBackField),
                labeled("Search", searchField),
                loadButton,
                searchButton,
                refreshButton,
                controlsSpacer,
                outletsMenu
        );
        controls.setAlignment(Pos.CENTER_LEFT);

        ToggleButton browseModeBtn = new ToggleButton("Search Mode");
        digestModeButton = new ToggleButton("Digest Mode");
        gdeltModeButton = new ToggleButton("GDELT Trends");
        browseModeBtn.getStyleClass().add("secondary-btn");
        digestModeButton.getStyleClass().add("secondary-btn");
        gdeltModeButton.getStyleClass().add("secondary-btn");
        ToggleGroup modeGroup = new ToggleGroup();
        browseModeBtn.setToggleGroup(modeGroup);
        digestModeButton.setToggleGroup(modeGroup);
        gdeltModeButton.setToggleGroup(modeGroup);
        browseModeBtn.setSelected(true);
        HBox modes = new HBox(8, browseModeBtn, digestModeButton, gdeltModeButton);
        modes.setAlignment(Pos.CENTER_LEFT);

        Label title = new Label("Baseline Analysis Browser");
        title.getStyleClass().add("app-title");
        systemStatusIcon.getStyleClass().add("system-status-icon");
        systemStatusTooltip.setShowDelay(javafx.util.Duration.millis(80));
        systemStatusTooltip.setHideDelay(javafx.util.Duration.millis(80));
        Tooltip.install(systemStatusIcon, systemStatusTooltip);
        Region titleSpacer = new Region();
        HBox.setHgrow(titleSpacer, Priority.ALWAYS);
        HBox titleRow = new HBox(10, title, titleSpacer, systemStatusIcon);
        titleRow.setAlignment(Pos.CENTER_LEFT);

        newsApiStatusLabel.getStyleClass().add("detail-meta");
        statusLabel.getStyleClass().add("detail-meta");
        refreshProgressBar.setPrefWidth(360);
        refreshProgressBar.setVisible(false);
        refreshProgressBar.setManaged(false);
        VBox top = new VBox(6, titleRow, controls, modes, newsApiStatusLabel, statusLabel, refreshProgressBar);
        top.getStyleClass().add("top-panel");
        top.setPadding(new Insets(10));

        configureList();
        VBox leftPane = buildLeftPane();
        VBox rightPane = buildRightPane();

        SplitPane split = new SplitPane(leftPane, rightPane);
        split.setDividerPositions(0.38);
        split.getStyleClass().add("main-split");

        VBox digestView = buildDigestView();
        VBox gdeltView = buildGdeltView();
        setViewVisible(split, true);
        setViewVisible(digestView, false);
        setViewVisible(gdeltView, false);

        StackPane centerStack = new StackPane(split, digestView, gdeltView);
        modeGroup.selectedToggleProperty().addListener((obs, oldValue, newValue) -> {
            boolean digestMode = newValue == digestModeButton;
            boolean gdeltMode = newValue == gdeltModeButton;
            setViewVisible(split, !digestMode && !gdeltMode);
            setViewVisible(digestView, digestMode && !gdeltMode);
            setViewVisible(gdeltView, gdeltMode);
        });

        BorderPane root = new BorderPane();
        root.setTop(top);
        root.setCenter(centerStack);
        root.getStyleClass().add("root-pane");

        Scene scene = new Scene(root, 1220, 860);
        var css = getClass().getResource("/analysis-browser.css");
        if (css != null) {
            scene.getStylesheets().add(css.toExternalForm());
        }

        stage.setTitle("Baseline Analysis Browser");
        stage.setScene(scene);
        stage.show();

        refreshNewsApiStatusLabel();
        refreshSystemStatusTooltip();
        loadData(true);
        startAutoRefreshScheduler();
    }

    @Override
    public void stop() {
        if (autoRefreshScheduler != null) {
            autoRefreshScheduler.shutdownNow();
            autoRefreshScheduler = null;
        }
    }

    private void configureList() {
        listView.getStyleClass().add("analysis-list");
        listView.setCellFactory(v -> new CompactCell());
        listView.getSelectionModel().selectedItemProperty().addListener((obs, oldValue, newValue) -> showDetail(newValue));
    }

    private void wireFilterListeners() {
        for (CheckBox box : List.of(bbcBox, apBox, nprBox, bloombergBox, guardianBox, france24Box, propublicaBox, cfrBox, ftBox)) {
            box.selectedProperty().addListener((obs, oldValue, newValue) -> refreshList());
        }
    }

    private VBox buildLeftPane() {
        Label section = new Label("Results");
        section.getStyleClass().add("section-title");

        VBox box = new VBox(10, section, listView);
        box.setPadding(new Insets(14));
        box.getStyleClass().add("pane-card");
        VBox.setVgrow(listView, Priority.ALWAYS);
        return box;
    }

    private VBox buildRightPane() {
        detailTitle.getStyleClass().add("detail-title");
        detailTitle.setWrapText(true);
        detailTitle.setMaxWidth(Double.MAX_VALUE);
        detailTitle.setTextOverrun(OverrunStyle.CLIP);
        detailTitle.setMinHeight(Region.USE_PREF_SIZE);
        detailMeta.getStyleClass().add("detail-meta");
        detailMetaBadges.getStyleClass().add("metadata-badges");
        detailMetaBadges.setHgap(6);
        detailMetaBadges.setVgap(6);
        detailBias.getStyleClass().add("detail-meta");
        detailImageMeta.getStyleClass().add("detail-meta");
        detailImageMeta.setWrapText(true);

        detailSummary.setEditable(false);
        detailSummary.setWrapText(true);
        detailSummary.getStyleClass().add("detail-text");
        detailSummary.setPromptText("Summary");
        detailSummary.setPrefRowCount(10);
        detailSummary.setMinHeight(180);
        detailSummary.setPrefHeight(220);

        detailTake.setEditable(false);
        detailTake.setWrapText(true);
        detailTake.getStyleClass().add("detail-text");
        detailTake.setPromptText("Source take");
        detailTake.setPrefRowCount(10);
        detailTake.setMinHeight(180);
        detailTake.setPrefHeight(220);

        detailImage.setPreserveRatio(true);
        detailImage.setFitWidth(560);
        detailImage.setFitHeight(200);
        detailImage.setSmooth(true);
        detailImage.setVisible(false);
        detailImageFrame.getChildren().setAll(detailImage);
        detailImageFrame.getStyleClass().add("detail-image-frame");
        detailImageFrame.setVisible(false);
        detailImageFrame.setManaged(false);

        Label topicsLabel = new Label("Topics");
        Label biasChartLabel = new Label("Bias vs Reliability (estimated)");
        biasChartLabel.getStyleClass().add("detail-meta");
        StackPane biasChartFrame = new StackPane(biasReliabilityCanvas);
        biasChartFrame.getStyleClass().add("bias-chart-frame");
        biasChartFrame.setMinHeight(180);
        biasChartFrame.setPrefHeight(180);
        biasChartFrame.setMaxHeight(180);
        Label summaryLabel = new Label("Summary");
        Label takeLabel = new Label("Source Take");
        VBox detailContent = new VBox(10,
                detailTitle,
                detailMeta,
                detailMetaBadges,
                detailBias,
                biasChartLabel,
                biasChartFrame,
                detailImageFrame,
                detailImageMeta,
                topicsLabel,
                detailTopics,
                summaryLabel,
                detailSummary,
                takeLabel,
                detailTake
        );
        detailContent.getStyleClass().add("detail-content");

        detailScroll = new ScrollPane(detailContent);
        detailScroll.setFitToWidth(true);
        detailScroll.setHbarPolicy(ScrollPane.ScrollBarPolicy.NEVER);
        detailScroll.setVbarPolicy(ScrollPane.ScrollBarPolicy.AS_NEEDED);
        detailScroll.getStyleClass().add("detail-scroll");

        // TextArea consumes scroll events by default — forward them to the outer ScrollPane
        for (TextArea ta : List.of(detailSummary, detailTake)) {
            ta.addEventFilter(ScrollEvent.SCROLL, e -> {
                detailScroll.fireEvent(e.copyFor(detailScroll, detailScroll));
                e.consume();
            });
        }

        VBox box = new VBox(detailScroll);
        box.setPadding(new Insets(14));
        box.getStyleClass().add("pane-card");
        VBox.setVgrow(detailScroll, Priority.ALWAYS);
        // Bind canvas to the ScrollPane's own width (not the outer box) so it never
        // exceeds the viewport regardless of scrollbar presence.
        // detailScroll.width = box.width - 28px box-padding.
        // Subtract an extra 48px to clear the vertical scrollbar + detailContent CSS padding.
        biasReliabilityCanvas.widthProperty().bind(detailScroll.widthProperty().subtract(48));
        biasReliabilityCanvas.heightProperty().set(160);
        biasReliabilityCanvas.widthProperty().addListener((obs, oldVal, newVal) -> drawBiasReliabilityChart(activeDetailItem));
        // Lock horizontal scroll to 0 — hbarPolicy=NEVER hides the bar but does not
        // prevent the hvalue from drifting when content momentarily overflows.
        detailScroll.hvalueProperty().addListener((obs, oldVal, newVal) -> {
            if (newVal.doubleValue() != 0.0) detailScroll.setHvalue(0.0);
        });
        return box;
    }

    private VBox buildDigestView() {
        HBox digestInputs = new HBox(10,
                labeled("Topic", digestTopicField),
                labeled("Image URL", digestImageField),
                labeled("Image Credit", digestCreditField)
        );
        for (javafx.scene.Node n : digestInputs.getChildren()) {
            HBox.setHgrow(n, Priority.ALWAYS);
        }
        digestResultBox.setFillWidth(true);
        ScrollPane digestScroll = new ScrollPane(digestResultBox);
        digestScroll.setFitToWidth(true);
        digestScroll.setPrefViewportHeight(320);
        digestScroll.getStyleClass().add("digest-scroll");

        Button digestBtn = new Button("Build Digest");
        digestBtn.getStyleClass().add("primary-btn");
        digestBtn.setOnAction(e -> buildDigest());

        Button sendEmailBtn = new Button("Send to Email");
        sendEmailBtn.getStyleClass().add("secondary-btn");
        sendEmailBtn.setTooltip(new Tooltip("Email the currently displayed digest"));
        sendEmailBtn.setOnAction(e -> sendCurrentDigestEmail());

        digestEmailStatusLabel.getStyleClass().add("detail-meta");

        HBox digestButtons = new HBox(10, digestBtn, sendEmailBtn);
        digestButtons.setAlignment(Pos.CENTER_LEFT);
        VBox content = new VBox(10, digestInputs, digestButtons, digestEmailStatusLabel, digestScroll);
        content.setPadding(new Insets(10));
        VBox.setVgrow(digestScroll, Priority.ALWAYS);
        content.getStyleClass().addAll("pane-card", "digest-pane");
        return content;
    }

    private VBox buildGdeltView() {
        gdeltRefreshButton = new Button("Fetch Latest GDELT");
        gdeltRefreshButton.getStyleClass().add("primary-btn");
        gdeltRefreshButton.setOnAction(e -> runGdeltRefresh());
        gdeltGenerateDigestsButton = new Button("Generate Digests");
        gdeltGenerateDigestsButton.getStyleClass().add("secondary-btn");
        gdeltGenerateDigestsButton.setDisable(true);
        gdeltGenerateDigestsButton.setOnAction(e -> generateDigestsFromGdelt());

        Region rowSpacer = new Region();
        HBox.setHgrow(rowSpacer, Priority.ALWAYS);
        HBox inputs = new HBox(10,
                labeled("Rows Scan Limit", gdeltRowsField),
                rowSpacer,
                gdeltRefreshButton,
                gdeltGenerateDigestsButton
        );
        gdeltRowsField.setOnAction(e -> runGdeltRefresh());
        gdeltRowsField.setPrefWidth(160);
        inputs.setAlignment(Pos.CENTER_LEFT);

        gdeltStatusLabel.getStyleClass().add("detail-meta");
        gdeltHoverLabel.getStyleClass().add("detail-meta");
        gdeltHoverLabel.setText("Hover a hotspot dot to inspect location details.");
        gdeltResultBox.setFillWidth(true);
        gdeltResultBox.getStyleClass().add("digest-shell");

        ScrollPane gdeltScroll = new ScrollPane(gdeltResultBox);
        gdeltScroll.setFitToWidth(true);
        gdeltScroll.setHbarPolicy(ScrollPane.ScrollBarPolicy.NEVER);
        gdeltScroll.getStyleClass().add("digest-scroll");

        VBox content = new VBox(10, inputs, gdeltStatusLabel, gdeltHoverLabel, gdeltScroll);
        content.setPadding(new Insets(10));
        VBox.setVgrow(gdeltScroll, Priority.ALWAYS);
        content.getStyleClass().addAll("pane-card", "digest-pane");
        return content;
    }

    private static CheckMenuItem bindOutletMenuItem(String label, CheckBox box) {
        CheckMenuItem item = new CheckMenuItem(label);
        item.setSelected(box.isSelected());
        item.selectedProperty().bindBidirectional(box.selectedProperty());
        return item;
    }

    private void showDetail(ArticleAnalysis item) {
        if (item == null) {
            activeDetailItem = null;
            detailTitle.setText("Select an article");
            detailMeta.setText("");
            detailMetaBadges.getChildren().clear();
            detailBias.setText("");
            detailSummary.clear();
            detailTake.clear();
            detailTopics.getChildren().clear();
            detailImage.setImage(null);
            detailImage.setVisible(false);
            detailImageFrame.setVisible(false);
            detailImageFrame.setManaged(false);
            detailImageMeta.setText("");
            drawBiasReliabilityChart(null);
            return;
        }

        activeDetailItem = item;
        Platform.runLater(() -> detailScroll.setVvalue(0));
        detailTitle.setText(safe(item.title()));
        detailMeta.setText(displaySource(item.source()) + " | " + (item.publishedAt() == null ? "" : item.publishedAt()));
        renderMetadataBadges(item);
        if (item.biasLabel() != null && !item.biasLabel().isBlank()) {
            String why = item.biasRationale() == null ? "" : " | " + item.biasRationale();
            detailBias.setText("Bias: " + item.biasLabel() + why);
        } else {
            detailBias.setText("");
        }
        drawBiasReliabilityChart(item);
        detailSummary.setText(safe(item.summary()));
        detailTake.setText(safe(item.sourceTake()));
        String imageUrl = resolveImageUrl(item);
        setDetailImage(imageUrl, item.source());

        detailTopics.getChildren().clear();
        if (item.topics() != null) {
            for (String t : item.topics()) {
                Label chip = new Label(t);
                chip.getStyleClass().add("topic-chip");
                detailTopics.getChildren().add(chip);
            }
        }
    }

    private void setDetailImage(String imageUrl, String source) {
        if (imageUrl == null || imageUrl.isBlank()) {
            detailImage.setImage(null);
            detailImage.setVisible(false);
            detailImageFrame.setVisible(false);
            detailImageFrame.setManaged(false);
            detailImageMeta.setText("");
            return;
        }
        requestedImageUrl = imageUrl;
        detailImageMeta.setText("Loading image...");
        Task<Image> task = new Task<>() {
            @Override
            protected Image call() throws Exception {
                return fetchImage(imageUrl);
            }
        };
        task.setOnSucceeded(e -> {
            if (!imageUrl.equals(requestedImageUrl)) return;
            Image img = task.getValue();
            if (img == null || img.isError()) {
                detailImage.setImage(null);
                detailImage.setVisible(false);
                detailImageFrame.setVisible(false);
                detailImageFrame.setManaged(false);
                detailImageMeta.setText("Image unavailable");
                return;
            }
            detailImage.setImage(img);
            detailImage.setVisible(true);
            detailImageFrame.setVisible(true);
            detailImageFrame.setManaged(true);
            detailImageMeta.setText("Image source: " + (source == null ? "" : source.toUpperCase()) + " | " + imageUrl);
        });
        task.setOnFailed(e -> {
            if (!imageUrl.equals(requestedImageUrl)) return;
            detailImage.setImage(null);
            detailImage.setVisible(false);
            detailImageFrame.setVisible(false);
            detailImageFrame.setManaged(false);
            detailImageMeta.setText("Image unavailable");
        });
        Thread t = new Thread(task, "image-loader");
        t.setDaemon(true);
        t.start();
    }

    private void buildDigest() {
        String topic = digestTopicField.getText().trim();
        if (topic.isBlank()) return;
        currentDigestTopics.clear();
        currentDigestTopics.add(topic);
        digestEmailStatusLabel.setText("");
        buildDigestForTopic(topic, false);
    }

    private void buildDigestForTopic(String topic, boolean append) {
        if (topic == null || topic.isBlank()) return;

        List<ArticleAnalysis> matches = allItems.stream()
                .filter(a -> fuzzyMatch(topic, a))
                .sorted(Comparator.comparing(ArticleAnalysis::publishedAt, Comparator.nullsLast(Comparator.reverseOrder())))
                .toList();

        if (!append) digestResultBox.getChildren().clear();
        digestResultBox.getStyleClass().add("digest-shell");
        Set<String> matchedSources = matches.stream()
                .map(ArticleAnalysis::source)
                .filter(s -> s != null && !s.isBlank())
                .collect(Collectors.toCollection(LinkedHashSet::new));
        String subtitle = matches.size() + " matching articles across " + matchedSources.size() + " outlets";
        VBox header = new VBox(4,
                digestLabel("Topic: " + topic, "digest-topic"),
                digestLabel(subtitle, "digest-subtitle")
        );
        header.getStyleClass().add("digest-header");
        if (append && !digestResultBox.getChildren().isEmpty()) {
            Separator sep = new Separator();
            sep.getStyleClass().add("digest-separator");
            digestResultBox.getChildren().add(sep);
        }
        digestResultBox.getChildren().add(header);

        if (matches.isEmpty()) {
            digestResultBox.getChildren().add(digestLabel("No matching analyzed articles found for this topic.", "digest-line"));
            return;
        }

        digestResultBox.getChildren().add(buildDigestImageStrip(matches));
        digestResultBox.getChildren().add(buildConsensusSection(matches));
        digestResultBox.getChildren().add(buildNuanceSection(matches));
        digestResultBox.getChildren().add(buildCoverageSection(matches));
    }

    private static Label digestLabel(String text, String styleClass) {
        Label l = new Label(safe(text));
        l.setWrapText(true);
        l.setMaxWidth(Double.MAX_VALUE);
        l.getStyleClass().add(styleClass);
        return l;
    }

    private void runGdeltRefresh() {
        if (gdeltRefreshButton != null) gdeltRefreshButton.setDisable(true);
        if (gdeltGenerateDigestsButton != null) gdeltGenerateDigestsButton.setDisable(true);
        int maxRows = Math.max(10000, parseInt(gdeltRowsField.getText(), 250000));
        gdeltStatusLabel.setText("Fetching latest GDELT events file...");
        Task<GdeltTopicsService.GdeltTopicsReport> task = new Task<>() {
            @Override
            protected GdeltTopicsService.GdeltTopicsReport call() throws Exception {
                GdeltTopicsService service = new GdeltTopicsService();
                return service.fetchAndAnalyzeLatest(Path.of("data"), maxRows);
            }
        };
        task.setOnSucceeded(e -> {
            GdeltTopicsService.GdeltTopicsReport report = task.getValue();
            lastGdeltReport = report;
            renderGdeltReport(report);
            gdeltStatusLabel.setText("Loaded " + report.sourceFile() + " | scanned " + report.rowsScanned() + " rows");
            refreshSystemStatusTooltip();
            if (gdeltRefreshButton != null) gdeltRefreshButton.setDisable(false);
            if (gdeltGenerateDigestsButton != null) gdeltGenerateDigestsButton.setDisable(report.topTopics().isEmpty());
        });
        task.setOnFailed(e -> {
            String msg = task.getException() == null ? "Unknown GDELT error" : safe(task.getException().getMessage());
            gdeltStatusLabel.setText("GDELT load failed: " + msg);
            refreshSystemStatusTooltip();
            if (gdeltRefreshButton != null) gdeltRefreshButton.setDisable(false);
            if (gdeltGenerateDigestsButton != null) gdeltGenerateDigestsButton.setDisable(true);
        });
        Thread t = new Thread(task, "gdelt-refresh");
        t.setDaemon(true);
        t.start();
    }

    private void renderGdeltReport(GdeltTopicsService.GdeltTopicsReport report) {
        gdeltResultBox.getChildren().clear();

        VBox header = new VBox(4,
                digestLabel("GDELT Most Talked Topics", "digest-topic"),
                digestLabel(report.sourceFile() + " | URLs parsed: " + report.rowsWithUrl(), "digest-subtitle")
        );
        header.getStyleClass().add("digest-header");
        gdeltResultBox.getChildren().add(header);
        gdeltResultBox.getChildren().add(buildGdeltWordMap(report.topTopics()));
        gdeltResultBox.getChildren().add(buildGdeltWorldMap(report.topLocations()));

        VBox topics = new VBox(6);
        topics.getStyleClass().add("digest-source");
        topics.getChildren().add(digestLabel("Top Topics", "digest-source-title"));
        for (GdeltTopicsService.TopicCount t : report.topTopics()) {
            topics.getChildren().add(digestLabel("• " + t.name() + " (" + t.count() + ")", "digest-line"));
        }
        gdeltResultBox.getChildren().add(topics);

        VBox domains = new VBox(6);
        domains.getStyleClass().add("digest-source");
        domains.getChildren().add(digestLabel("Top Domains", "digest-source-title"));
        for (GdeltTopicsService.TopicCount d : report.topDomains()) {
            domains.getChildren().add(digestLabel("• " + d.name() + " (" + d.count() + ")", "digest-line"));
        }
        gdeltResultBox.getChildren().add(domains);

        VBox samples = new VBox(6);
        samples.getStyleClass().add("digest-source");
        samples.getChildren().add(digestLabel("Sample URLs", "digest-source-title"));
        for (String u : report.sampleUrls()) {
            samples.getChildren().add(digestLabel("• " + u, "digest-line"));
        }
        gdeltResultBox.getChildren().add(samples);
    }

    private VBox buildGdeltWordMap(List<GdeltTopicsService.TopicCount> topTopics) {
        VBox section = new VBox(8);
        section.getStyleClass().add("digest-source");
        section.getChildren().add(digestLabel("Word Map", "digest-source-title"));
        if (topTopics == null || topTopics.isEmpty()) {
            section.getChildren().add(digestLabel("No topic words to display.", "digest-line"));
            return section;
        }
        List<GdeltTopicsService.TopicCount> candidates = topTopics.stream()
                .filter(t -> isDigestCandidateTopic(t.name()))
                .limit(35)
                .toList();
        if (candidates.isEmpty()) {
            section.getChildren().add(digestLabel("No specific topic words available after filtering generic terms.", "digest-line"));
            return section;
        }

        Pane cloudPane = new Pane();
        cloudPane.getStyleClass().add("gdelt-cloud-pane");
        cloudPane.setMinHeight(320);
        cloudPane.setPrefHeight(360);

        List<Label> words = new ArrayList<>();
        int max = candidates.stream().mapToInt(GdeltTopicsService.TopicCount::count).max().orElse(1);
        int min = candidates.stream().mapToInt(GdeltTopicsService.TopicCount::count).min().orElse(1);
        for (GdeltTopicsService.TopicCount t : candidates) {
            double ratio = (max == min) ? 1.0 : ((double) (t.count() - min) / (double) (max - min));
            double size = 14.0 + (ratio * 54.0);
            Label word = new Label(t.name());
            word.getStyleClass().add("gdelt-word");
            word.setStyle("-fx-font-size: " + String.format(Locale.US, "%.1fpx; -fx-text-fill: %s;", size, gdeltWordColor(t.name())));
            int hash = Math.abs(Objects.hash(t.name()));
            if ((hash % 3) == 0) {
                int tilt = (hash % 2 == 0) ? 8 : -8;
                word.setRotate(tilt);
            }
            words.add(word);
        }
        cloudPane.getChildren().setAll(words);
        Runnable layout = () -> layoutWordCloud(cloudPane, words);
        cloudPane.widthProperty().addListener((obs, oldValue, newValue) -> layout.run());
        cloudPane.heightProperty().addListener((obs, oldValue, newValue) -> layout.run());
        Platform.runLater(layout);

        section.getChildren().add(cloudPane);
        return section;
    }

    private VBox buildGdeltWorldMap(List<GdeltTopicsService.LocationHotspot> hotspots) {
        VBox section = new VBox(8);
        section.getStyleClass().add("digest-source");
        section.getChildren().add(digestLabel("Global Event Hotspots", "digest-source-title"));
        if (hotspots == null || hotspots.isEmpty()) {
            section.getChildren().add(digestLabel("No geolocation metadata available in current GDELT sample.", "digest-line"));
            return section;
        }

        StackPane mapFrame = new StackPane();
        mapFrame.getStyleClass().add("gdelt-map-frame");
        mapFrame.setMinHeight(320);
        mapFrame.setPrefHeight(460);
        mapFrame.setMaxWidth(Double.MAX_VALUE);

        ImageView mapImage = new ImageView();
        mapImage.getStyleClass().add("gdelt-map-image");
        mapImage.setPreserveRatio(false);
        mapImage.setSmooth(true);
        gdeltMapImage = loadGdeltMapImage();
        mapImage.setImage(gdeltMapImage);

        Canvas mapCanvas = new Canvas(1, 1);
        mapCanvas.getStyleClass().add("gdelt-map-canvas");
        mapCanvas.setVisible(gdeltMapImage == null);
        mapCanvas.setManaged(false);
        mapImage.setVisible(gdeltMapImage != null);
        mapImage.setManaged(false);

        Pane overlay = new Pane();
        overlay.setMouseTransparent(false);
        overlay.setPickOnBounds(false);
        overlay.getStyleClass().add("gdelt-map-overlay");
        overlay.setPrefSize(900, 450);

        Runnable relayout = () -> {
            double frameW = Math.max(360, mapFrame.getWidth() - 8);
            double frameH = Math.max(220, mapFrame.getHeight() - 8);
            double mapW = frameW;
            double mapH = frameH;
            mapImage.setFitWidth(mapW);
            mapImage.setFitHeight(mapH);
            mapCanvas.setWidth(mapW);
            mapCanvas.setHeight(mapH);
            overlay.setPrefSize(mapW, mapH);
            if (gdeltMapImage == null) {
                drawWorldBasemap(mapCanvas);
            }
            renderMapPins(overlay, hotspots, mapW, mapH);
        };
        mapFrame.widthProperty().addListener((obs, oldValue, newValue) -> Platform.runLater(relayout));
        mapFrame.heightProperty().addListener((obs, oldValue, newValue) -> Platform.runLater(relayout));
        Platform.runLater(relayout);

        mapFrame.getChildren().addAll(mapImage, mapCanvas, overlay);
        section.getChildren().add(mapFrame);
        section.getChildren().add(digestLabel("Hover a pin for location, mention count, and top local topic.", "detail-meta"));
        return section;
    }

    private Image loadGdeltMapImage() {
        try {
            var url = getClass().getResource("/world-map-equirect.png");
            if (url == null) return null;
            Image img = new Image(url.toExternalForm());
            return img.isError() ? null : img;
        } catch (Exception ignored) {
            return null;
        }
    }

    private void drawWorldBasemap(Canvas canvas) {
        if (canvas == null) return;
        GraphicsContext gc = canvas.getGraphicsContext2D();
        double w = Math.max(10, canvas.getWidth());
        double h = Math.max(10, canvas.getHeight());
        gc.clearRect(0, 0, w, h);

        gc.setFill(Color.web("#061c32"));
        gc.fillRect(0, 0, w, h);
        gc.setFill(Color.web("#0a2d4d", 0.35));
        gc.fillRect(0, h * 0.52, w, h * 0.48);

        gc.setStroke(Color.web("#2c4f74", 0.55));
        gc.setLineWidth(1.0);
        for (int i = 1; i < 6; i++) {
            double y = h * i / 6.0;
            gc.strokeLine(0, y, w, y);
        }
        for (int i = 1; i < 12; i++) {
            double x = w * i / 12.0;
            gc.strokeLine(x, 0, x, h);
        }

        gc.setFill(Color.web("#0f436b", 0.96));
        fillContinent(gc, w, h, new double[]{
                0.07, 0.16, 0.11, 0.13, 0.18, 0.10, 0.22, 0.16, 0.28, 0.20, 0.33, 0.30, 0.34, 0.41,
                0.32, 0.48, 0.29, 0.56, 0.27, 0.63, 0.24, 0.71, 0.22, 0.78, 0.19, 0.82, 0.15, 0.77,
                0.12, 0.66, 0.10, 0.55, 0.09, 0.45, 0.08, 0.32
        }); // North America
        fillContinent(gc, w, h, new double[]{
                0.25, 0.58, 0.29, 0.62, 0.34, 0.67, 0.35, 0.75, 0.36, 0.84, 0.34, 0.93, 0.31, 0.99,
                0.27, 0.95, 0.24, 0.86, 0.23, 0.76, 0.24, 0.67
        }); // South America
        fillContinent(gc, w, h, new double[]{
                0.47, 0.22, 0.50, 0.20, 0.53, 0.19, 0.56, 0.22, 0.57, 0.26, 0.55, 0.30, 0.52, 0.31,
                0.49, 0.29, 0.47, 0.25
        }); // Europe
        fillContinent(gc, w, h, new double[]{
                0.49, 0.30, 0.56, 0.32, 0.59, 0.39, 0.61, 0.46, 0.60, 0.56, 0.59, 0.64, 0.58, 0.72,
                0.54, 0.80, 0.50, 0.87, 0.46, 0.80, 0.43, 0.71, 0.42, 0.60, 0.41, 0.48, 0.44, 0.40
        }); // Africa
        fillContinent(gc, w, h, new double[]{
                0.55, 0.21, 0.60, 0.18, 0.66, 0.16, 0.72, 0.18, 0.78, 0.22, 0.83, 0.28, 0.86, 0.35,
                0.84, 0.41, 0.80, 0.46, 0.74, 0.49, 0.68, 0.50, 0.63, 0.48, 0.59, 0.44, 0.57, 0.39,
                0.55, 0.34
        }); // Central + East Asia
        fillContinent(gc, w, h, new double[]{
                0.70, 0.45, 0.75, 0.46, 0.80, 0.51, 0.84, 0.56, 0.87, 0.63, 0.90, 0.70, 0.88, 0.75,
                0.84, 0.80, 0.80, 0.79, 0.76, 0.77, 0.73, 0.71, 0.70, 0.64, 0.68, 0.57, 0.67, 0.50
        }); // South Asia + SE Asia
        fillContinent(gc, w, h, new double[]{
                0.81, 0.86, 0.84, 0.88, 0.88, 0.92, 0.90, 0.96, 0.87, 0.99, 0.83, 0.97, 0.79, 0.93
        }); // Australia
        fillContinent(gc, w, h, new double[]{
                0.83, 0.12, 0.86, 0.10, 0.90, 0.11, 0.93, 0.15, 0.90, 0.18, 0.86, 0.18
        }); // Far East Russia
        fillContinent(gc, w, h, new double[]{
                0.37, 0.95, 0.42, 0.94, 0.44, 0.98, 0.39, 1.00
        }); // Antarctica fragment west
        fillContinent(gc, w, h, new double[]{
                0.52, 0.96, 0.58, 0.95, 0.62, 0.99, 0.55, 1.00
        }); // Antarctica fragment center
        fillContinent(gc, w, h, new double[]{
                0.70, 0.96, 0.76, 0.95, 0.79, 0.99, 0.72, 1.00
        }); // Antarctica fragment east

        gc.setStroke(Color.web("#3d6d97", 0.55));
        gc.setLineWidth(0.8);
        gc.strokeRect(0.5, 0.5, w - 1.0, h - 1.0);
    }

    private static void fillContinent(GraphicsContext gc, double w, double h, double[] points) {
        int n = points.length / 2;
        double[] xs = new double[n];
        double[] ys = new double[n];
        for (int i = 0; i < n; i++) {
            xs[i] = points[i * 2] * w;
            ys[i] = points[(i * 2) + 1] * h;
        }
        gc.fillPolygon(xs, ys, n);
    }

    private void renderMapPins(Pane overlay, List<GdeltTopicsService.LocationHotspot> hotspots, double width, double height) {
        if (overlay == null) return;
        overlay.getChildren().clear();
        if (hotspots == null || hotspots.isEmpty()) return;
        if (width <= 1 || height <= 1) return;
        List<GdeltTopicsService.LocationHotspot> top = pickDiverseHotspots(hotspots, 240);
        int maxRows = top.stream().mapToInt(GdeltTopicsService.LocationHotspot::rows).max().orElse(1);

        for (GdeltTopicsService.LocationHotspot h : top) {
            double x = ((h.lon() + 180.0) / 360.0) * width;
            double y = ((90.0 - h.lat()) / 180.0) * height;
            double scale = maxRows <= 1 ? 1.0 : ((double) h.rows() / (double) maxRows);
            double size = 6.0 + (12.0 * Math.sqrt(Math.max(0.0, scale)));
            double hitSize = Math.max(14.0, size + 8.0);

            StackPane hotspot = new StackPane();
            hotspot.setPrefSize(hitSize, hitSize);
            hotspot.setMinSize(hitSize, hitSize);
            hotspot.setMaxSize(hitSize, hitSize);
            hotspot.setLayoutX(Math.max(0, Math.min(width - hitSize, x - (hitSize / 2.0))));
            hotspot.setLayoutY(Math.max(0, Math.min(height - hitSize, y - (hitSize / 2.0))));
            hotspot.setCursor(javafx.scene.Cursor.HAND);
            hotspot.setPickOnBounds(true);

            Region pinDot = new Region();
            pinDot.getStyleClass().add("gdelt-map-pin");
            pinDot.setPrefSize(size, size);
            pinDot.setMinSize(size, size);
            pinDot.setMaxSize(size, size);
            pinDot.setMouseTransparent(true);
            hotspot.getChildren().add(pinDot);

            String tip = locationTooltipText(h);
            Tooltip tooltip = new Tooltip(tip);
            tooltip.setShowDelay(javafx.util.Duration.millis(80));
            tooltip.setHideDelay(javafx.util.Duration.millis(40));
            Tooltip.install(hotspot, tooltip);
            hotspot.setOnMouseEntered(e -> gdeltHoverLabel.setText(tip.replace('\n', ' ')));
            hotspot.setOnMouseExited(e -> gdeltHoverLabel.setText("Hover a hotspot dot to inspect location details."));
            overlay.getChildren().add(hotspot);
        }
    }

    private static List<GdeltTopicsService.LocationHotspot> pickDiverseHotspots(List<GdeltTopicsService.LocationHotspot> hotspots, int cap) {
        if (hotspots == null || hotspots.isEmpty()) return List.of();
        int hardCap = Math.max(1, cap);
        Map<String, List<GdeltTopicsService.LocationHotspot>> byCell = new LinkedHashMap<>();
        for (GdeltTopicsService.LocationHotspot h : hotspots) {
            int latCell = (int) Math.floor((h.lat() + 90.0) / 12.0);
            int lonCell = (int) Math.floor((h.lon() + 180.0) / 12.0);
            String key = latCell + ":" + lonCell;
            byCell.computeIfAbsent(key, k -> new ArrayList<>()).add(h);
        }
        for (List<GdeltTopicsService.LocationHotspot> list : byCell.values()) {
            list.sort(Comparator.comparingInt(GdeltTopicsService.LocationHotspot::rows).reversed());
        }

        List<GdeltTopicsService.LocationHotspot> chosen = new ArrayList<>();
        Set<String> seen = new LinkedHashSet<>();

        for (List<GdeltTopicsService.LocationHotspot> cell : byCell.values()) {
            if (cell.isEmpty()) continue;
            GdeltTopicsService.LocationHotspot first = cell.get(0);
            String id = hotspotId(first);
            if (seen.add(id)) chosen.add(first);
            if (chosen.size() >= hardCap) return chosen;
        }
        for (List<GdeltTopicsService.LocationHotspot> cell : byCell.values()) {
            if (cell.size() < 2) continue;
            GdeltTopicsService.LocationHotspot second = cell.get(1);
            String id = hotspotId(second);
            if (seen.add(id)) chosen.add(second);
            if (chosen.size() >= hardCap) return chosen;
        }

        List<GdeltTopicsService.LocationHotspot> remaining = hotspots.stream()
                .sorted(Comparator.comparingInt(GdeltTopicsService.LocationHotspot::rows).reversed())
                .toList();
        for (GdeltTopicsService.LocationHotspot h : remaining) {
            String id = hotspotId(h);
            if (seen.add(id)) {
                chosen.add(h);
                if (chosen.size() >= hardCap) break;
            }
        }
        return chosen;
    }

    private static String hotspotId(GdeltTopicsService.LocationHotspot h) {
        return safe(h.place()) + "|" + safe(h.countryCode()) + "|" + h.lat() + "|" + h.lon();
    }

    private static String locationTooltipText(GdeltTopicsService.LocationHotspot h) {
        return capitalize(safe(h.place()))
                + (safe(h.countryCode()).isBlank() ? "" : " (" + h.countryCode().toUpperCase(Locale.ROOT) + ")")
                + "\nMentions: " + h.rows()
                + "\nTop topic: " + capitalize(safe(h.topTopic())) + " (" + h.topTopicCount() + ")";
    }

    private void generateDigestsFromGdelt() {
        if (lastGdeltReport == null || lastGdeltReport.topTopics() == null || lastGdeltReport.topTopics().isEmpty()) {
            gdeltStatusLabel.setText("No GDELT topics loaded yet. Fetch latest first.");
            return;
        }
        List<String> topics = lastGdeltReport.topTopics().stream()
                .map(GdeltTopicsService.TopicCount::name)
                .filter(this::isDigestCandidateTopic)
                .limit(3)
                .toList();
        if (topics.isEmpty()) {
            gdeltStatusLabel.setText("No suitable GDELT topics for digest generation.");
            return;
        }
        if (digestModeButton != null) digestModeButton.setSelected(true);
        digestResultBox.getChildren().clear();
        boolean append = false;
        for (String topic : topics) {
            buildDigestForTopic(topic, append);
            append = true;
        }
        digestTopicField.setText(topics.get(0));
        currentDigestTopics.clear();
        currentDigestTopics.addAll(topics);
        digestEmailStatusLabel.setText("");
        gdeltStatusLabel.setText("Generated digests for: " + String.join(", ", topics) + " \u2014 use \"Send to Email\" to send");
    }

    private String maybeSendDigestsEmail(List<String> topics) {
        if (!hasAnyTodayAnalysisLoaded()) {
            return " | email skipped (no analyzed articles for today; showing fallback data)";
        }
        String apiKey = EnvVars.get("MAILERSEND_API_KEY", "MAILERSEND_TOKEN");
        String fromEmail = EnvVars.get("MAILERSEND_FROM_EMAIL", "SEND_FROM_MAIL");
        String toEmail = EnvVars.get("MAILERSEND_TO_EMAIL", "SEND_TO_MAIL");
        if (apiKey == null || apiKey.isBlank()
                || fromEmail == null || fromEmail.isBlank()
                || toEmail == null || toEmail.isBlank()) {
            return " | email skipped (set MAILERSEND_API_KEY, MAILERSEND_FROM_EMAIL, MAILERSEND_TO_EMAIL)";
        }
        String fromName = Optional.ofNullable(EnvVars.get("MAILERSEND_FROM_NAME")).orElse("Baseline Digest");
        String toName = Optional.ofNullable(EnvVars.get("MAILERSEND_TO_NAME")).orElse("Inbox");
        try {
            MailerSendClient client = new MailerSendClient(apiKey.trim(), fromEmail.trim(), fromName, toEmail.trim(), toName);
            String subject = "Baseline auto-digest: " + String.join(", ", topics);
            String html = buildDigestEmailHtml(topics);
            String text = buildDigestEmailText(topics);
            String messageId = client.sendDigestEmail(subject, html, text);
            return " | emailed (" + messageId + ")";
        } catch (Exception e) {
            return " | email failed: " + safe(e.getMessage());
        }
    }

    private void sendCurrentDigestEmail() {
        if (currentDigestTopics.isEmpty()) {
            digestEmailStatusLabel.setText("No digest loaded — build one first.");
            return;
        }
        digestEmailStatusLabel.setText("Sending…");
        String result = maybeSendDigestsEmail(new ArrayList<>(currentDigestTopics));
        // maybeSendDigestsEmail returns strings like " | emailed (id)" or " | email failed: ..."
        String msg = result.replaceFirst("^\\s*\\|\\s*", "").trim();
        digestEmailStatusLabel.setText(msg.isBlank() ? "Sent!" : msg);
    }

    private boolean hasAnyTodayAnalysisLoaded() {
        String today = LocalDate.now().toString();
        return sourceDateUsed.values().stream().anyMatch(today::equals);
    }

    private String buildDigestEmailHtml(List<String> topics) {
        StringBuilder sb = new StringBuilder();
        // Dark navy theme matching the in-app digest
        sb.append("<div style=\"margin:0;padding:0;background:#0a1220;font-family:Inter,Segoe UI,Roboto,Arial,sans-serif;color:#c8d8f0;\">");
        sb.append("<table role=\"presentation\" cellspacing=\"0\" cellpadding=\"0\" border=\"0\" width=\"100%\" style=\"background:#0a1220;padding:20px 0;\">");
        sb.append("<tr><td align=\"center\">");
        sb.append("<table role=\"presentation\" cellspacing=\"0\" cellpadding=\"0\" border=\"0\" width=\"760\" style=\"width:760px;max-width:95%;background:#0d1e35;border:1px solid #1a3a5c;\">");

        // Header
        sb.append("<tr><td style=\"padding:24px 28px;background:linear-gradient(135deg,#0a1f3d,#1a3a6a);\">");
        sb.append("<div style=\"font-size:12px;letter-spacing:0.12em;text-transform:uppercase;color:#7aafff;\">Baseline</div>");
        sb.append("<div style=\"font-size:36px;line-height:1.05;font-weight:800;margin-top:6px;color:#f0f7ff;\">GDELT Daily Digest</div>");
        sb.append("<div style=\"font-size:14px;margin-top:8px;color:#a0c4ff;\">");
        sb.append("Top topics: ").append(escapeHtml(String.join(", ", topics)));
        sb.append("</div></td></tr>");

        for (String topic : topics) {
            List<ArticleAnalysis> matches = prioritizeDigestMatches(allItems.stream()
                    .filter(a -> fuzzyMatch(topic, a))
                    .sorted(Comparator.comparing(ArticleAnalysis::publishedAt, Comparator.nullsLast(Comparator.reverseOrder())))
                    .limit(14)
                    .toList());

            sb.append("<tr><td style=\"padding:20px 28px 16px 28px;\">");

            // Topic header
            sb.append("<div style=\"background:#0e2240;border-left:4px solid #3a7bd5;padding:14px 16px;margin-bottom:14px;\">");
            sb.append("<div style=\"font-size:11px;letter-spacing:0.1em;text-transform:uppercase;color:#5a9fd4;margin-bottom:4px;\">Topic</div>");
            sb.append("<div style=\"font-size:28px;font-weight:800;color:#e8f4ff;line-height:1.1;\">").append(escapeHtml(capitalize(topic))).append("</div>");
            sb.append("<div style=\"font-size:13px;color:#7a9dbf;margin-top:6px;\">").append(matches.size()).append(" matching articles</div>");
            sb.append("</div>");

            // Images — up to 4 in a 2×2 grid
            List<String[]> images = topicImagesForEmail(matches);
            if (!images.isEmpty()) {
                sb.append("<table role=\"presentation\" cellspacing=\"0\" cellpadding=\"0\" border=\"0\" width=\"100%\" style=\"border-collapse:collapse;margin-bottom:14px;\">");
                for (int i = 0; i < images.size(); i += 2) {
                    sb.append("<tr>");
                    for (int j = i; j < Math.min(i + 2, images.size()); j++) {
                        String[] img = images.get(j);
                        sb.append("<td width=\"50%\" style=\"padding:3px;vertical-align:top;\">");
                        sb.append("<img src=\"").append(escapeHtml(img[0])).append("\" alt=\"").append(escapeHtml(img[1])).append("\" ");
                        sb.append("style=\"display:block;width:100%;height:170px;object-fit:cover;border:1px solid #1a3a5c;\"/>");
                        sb.append("<div style=\"font-size:11px;color:#7a9dbf;padding:4px 2px 0 2px;\">").append(escapeHtml(img[1])).append("</div>");
                        sb.append("</td>");
                    }
                    if (images.size() % 2 != 0 && i + 2 > images.size()) {
                        sb.append("<td width=\"50%\" style=\"padding:3px;\"></td>");
                    }
                    sb.append("</tr>");
                }
                sb.append("</table>");
            }

            // Consensus Facts
            List<String> consensus = consensusFacts(matches, 4);
            if (!consensus.isEmpty()) {
                sb.append("<div style=\"margin-bottom:14px;\">");
                sb.append("<div style=\"font-size:15px;font-weight:700;color:#e8f4ff;border-bottom:1px solid #1a3a5c;padding-bottom:7px;margin-bottom:10px;\">Consensus Facts</div>");
                for (String c : consensus) {
                    sb.append("<div style=\"font-size:13px;color:#a8c8e8;line-height:1.5;padding:4px 0 4px 12px;border-left:2px solid #3a7bd5;margin-bottom:6px;\">").append(escapeHtml(c)).append("</div>");
                }
                sb.append("</div>");
            }

            // Nuances And Angles — per-outlet coloured cards (2-column)
            Map<String, ArticleAnalysis> firstBySource = new LinkedHashMap<>();
            for (ArticleAnalysis a : matches) {
                String src = safe(a.source()).toLowerCase(Locale.ROOT);
                if (!firstBySource.containsKey(src)) firstBySource.put(src, a);
            }
            List<ArticleAnalysis> nuanceCards = firstBySource.values().stream().limit(6).toList();
            if (!nuanceCards.isEmpty()) {
                sb.append("<div style=\"margin-bottom:14px;\">");
                sb.append("<div style=\"font-size:15px;font-weight:700;color:#e8f4ff;border-bottom:1px solid #1a3a5c;padding-bottom:7px;margin-bottom:10px;\">Nuances And Angles</div>");
                sb.append("<table role=\"presentation\" cellspacing=\"0\" cellpadding=\"0\" border=\"0\" width=\"100%\" style=\"border-collapse:collapse;\">");
                for (int i = 0; i < nuanceCards.size(); i += 2) {
                    sb.append("<tr>");
                    for (int j = i; j < Math.min(i + 2, nuanceCards.size()); j++) {
                        ArticleAnalysis a = nuanceCards.get(j);
                        String borderColor = sourceEmailBorderColor(a.source());
                        String bgColor = sourceEmailBgColor(a.source());
                        sb.append("<td width=\"50%\" style=\"padding:4px;vertical-align:top;\">");
                        sb.append("<div style=\"background:").append(bgColor).append(";border:1.5px solid ").append(borderColor).append(";padding:12px 14px;\">");
                        sb.append("<div style=\"font-size:11px;font-weight:700;color:").append(borderColor).append(";text-transform:uppercase;margin-bottom:6px;\">").append(escapeHtml(displaySource(a.source()))).append("</div>");
                        sb.append("<div style=\"font-size:13px;color:#c0d8ef;line-height:1.45;\">").append(escapeHtml(firstSentence(a.sourceTake()))).append("</div>");
                        sb.append("</div></td>");
                    }
                    if (nuanceCards.size() % 2 != 0 && i + 2 > nuanceCards.size()) {
                        sb.append("<td width=\"50%\" style=\"padding:4px;\"></td>");
                    }
                    sb.append("</tr>");
                }
                sb.append("</table></div>");
            }

            // Representative Coverage
            List<ArticleAnalysis> coverage = matches.stream().limit(6).toList();
            if (!coverage.isEmpty()) {
                sb.append("<div style=\"margin-bottom:4px;\">");
                sb.append("<div style=\"font-size:15px;font-weight:700;color:#e8f4ff;border-bottom:1px solid #1a3a5c;padding-bottom:7px;margin-bottom:10px;\">Representative Coverage</div>");
                for (ArticleAnalysis a : coverage) {
                    String borderColor = sourceEmailBorderColor(a.source());
                    sb.append("<div style=\"padding:5px 0 5px 10px;border-left:2px solid ").append(borderColor).append(";margin-bottom:5px;\">");
                    sb.append("<span style=\"font-size:11px;font-weight:700;color:").append(borderColor).append(";text-transform:uppercase;margin-right:6px;\">").append(escapeHtml(displaySource(a.source()))).append("</span>");
                    sb.append("<span style=\"font-size:13px;color:#c0d8ef;\">").append(escapeHtml(safe(a.title()))).append("</span>");
                    sb.append("</div>");
                }
                sb.append("</div>");
            }

            sb.append("</td></tr>");
            sb.append("<tr><td style=\"height:1px;background:#1a3a5c;\"></td></tr>");
        }

        sb.append("<tr><td style=\"padding:16px 28px 24px 28px;color:#4a6a8a;font-size:12px;\">Generated by Baseline using top GDELT topic frequencies.</td></tr>");
        sb.append("</table></td></tr></table></div>");
        return sb.toString();
    }

    /** Returns up to 4 [imageUrl, caption] pairs for email image grid. */
    private List<String[]> topicImagesForEmail(List<ArticleAnalysis> matches) {
        List<String[]> result = new ArrayList<>();
        for (ArticleAnalysis a : matches) {
            if (result.size() >= 4) break;
            String url = digestImageUrl(a);
            if (url == null || url.isBlank()) continue;
            String lower = url.toLowerCase(Locale.ROOT);
            if (!lower.startsWith("http://") && !lower.startsWith("https://")) continue;
            if (lower.contains(".svg")) continue;
            String caption = displaySource(a.source()) + " | " + truncateEmail(safe(a.title()), 60);
            result.add(new String[]{url, caption});
        }
        return result;
    }

    private static String truncateEmail(String s, int max) {
        if (s == null || s.length() <= max) return s == null ? "" : s;
        return s.substring(0, max) + "\u2026";
    }

    private static String sourceEmailBorderColor(String source) {
        if (source == null) return "#3a7bd5";
        return switch (source.trim().toLowerCase(Locale.ROOT)) {
            case "bbc"       -> "#ffb703";
            case "ap"        -> "#ff4d6d";
            case "npr"       -> "#3a86ff";
            case "bloomberg" -> "#fca311";
            case "guardian"  -> "#66d9e8";
            case "france24"  -> "#59f4a3";
            case "propublica"-> "#ff6b6b";
            case "cfr"       -> "#ffd166";
            case "ft"        -> "#f6bd60";
            default          -> "#3a7bd5";
        };
    }

    private static String sourceEmailBgColor(String source) {
        if (source == null) return "#0d1e35";
        return switch (source.trim().toLowerCase(Locale.ROOT)) {
            case "bbc"       -> "#2a1f06";
            case "ap"        -> "#3a0e1d";
            case "npr"       -> "#0d234a";
            case "bloomberg" -> "#2e1a03";
            case "guardian"  -> "#07394a";
            case "france24"  -> "#0a3e26";
            case "propublica"-> "#3f1717";
            case "cfr"       -> "#2e200a";
            case "ft"        -> "#2e1a06";
            default          -> "#0d1e35";
        };
    }

    private String buildDigestEmailText(List<String> topics) {
        StringBuilder sb = new StringBuilder();
        sb.append("Baseline GDELT Auto-Digests\n");
        sb.append("Top topics: ").append(String.join(", ", topics)).append("\n\n");
        for (String topic : topics) {
            List<ArticleAnalysis> matches = prioritizeDigestMatches(allItems.stream()
                    .filter(a -> fuzzyMatch(topic, a))
                    .sorted(Comparator.comparing(ArticleAnalysis::publishedAt, Comparator.nullsLast(Comparator.reverseOrder())))
                    .limit(14)
                    .toList());
            sb.append("=== ").append(capitalize(topic)).append(" ===\n");
            sb.append("Coverage: ").append(matches.size()).append(" analyzed articles\n");
            List<String> consensus = consensusFacts(matches, 4);
            if (!consensus.isEmpty()) {
                sb.append("Consensus facts:\n");
                for (String c : consensus) sb.append("- ").append(c).append("\n");
            }
            List<String> nuances = nuanceAngles(matches, 4);
            if (!nuances.isEmpty()) {
                sb.append("Nuances:\n");
                for (String n : nuances) sb.append("- ").append(n).append("\n");
            }
            sb.append("\n");
        }
        return sb.toString();
    }

    private static List<String> consensusFacts(List<ArticleAnalysis> matches, int limit) {
        Map<String, Set<String>> topicSources = new LinkedHashMap<>();
        for (ArticleAnalysis a : matches) {
            if (a.topics() == null) continue;
            for (String raw : a.topics()) {
                if (raw == null || raw.isBlank()) continue;
                String key = raw.trim().toLowerCase(Locale.ROOT);
                topicSources.computeIfAbsent(key, k -> new LinkedHashSet<>()).add(safeSourceForDigest(a.source()));
            }
        }
        return topicSources.entrySet().stream()
                .filter(e -> e.getValue().size() >= 2)
                .sorted((a, b) -> Integer.compare(b.getValue().size(), a.getValue().size()))
                .limit(Math.max(1, limit))
                .map(e -> capitalize(e.getKey()) + " — reported by " + String.join(", ", e.getValue()))
                .toList();
    }

    private static List<String> nuanceAngles(List<ArticleAnalysis> matches, int limit) {
        Map<String, ArticleAnalysis> firstBySource = new LinkedHashMap<>();
        for (ArticleAnalysis a : matches) {
            String source = safe(a.source()).toLowerCase(Locale.ROOT);
            if (!firstBySource.containsKey(source)) firstBySource.put(source, a);
        }
        return firstBySource.values().stream()
                .limit(Math.max(1, limit))
                .map(a -> safeSourceForDigest(a.source()) + ": " + firstSentence(a.sourceTake()))
                .toList();
    }

    private static String safeSourceForDigest(String sourceId) {
        if (sourceId == null || sourceId.isBlank()) return "Source";
        return sourceId.trim().toUpperCase(Locale.ROOT);
    }

    private static String firstTopicImage(List<ArticleAnalysis> matches) {
        if (matches == null || matches.isEmpty()) return null;
        for (ArticleAnalysis a : matches) {
            String image = safe(a.imageUrl()).trim();
            if (image.isBlank()) continue;
            String lower = image.toLowerCase(Locale.ROOT);
            if (!lower.startsWith("http://") && !lower.startsWith("https://")) continue;
            if (lower.contains(".svg")) continue;
            return image;
        }
        return null;
    }

    private static String escapeHtml(String raw) {
        if (raw == null) return "";
        return raw.replace("&", "&amp;")
                .replace("<", "&lt;")
                .replace(">", "&gt;")
                .replace("\"", "&quot;");
    }

    private void layoutWordCloud(Pane pane, List<Label> words) {
        if (pane == null || words == null || words.isEmpty()) return;
        double width = Math.max(420, pane.getWidth());
        double height = Math.max(280, pane.getHeight());
        double cx = width * 0.5;
        double cy = height * 0.5;

        List<double[]> placed = new ArrayList<>();
        List<Label> sorted = new ArrayList<>(words);
        sorted.sort((a, b) -> Double.compare(fontSizeOf(b), fontSizeOf(a)));

        for (Label word : sorted) {
            word.applyCss();
            word.autosize();
            double ww = Math.max(8, word.getWidth());
            double wh = Math.max(8, word.getHeight());

            int seed = Math.abs(Objects.hash(word.getText()));
            boolean done = false;
            for (int step = 0; step < 1800; step++) {
                double angle = (seed % 360) * (Math.PI / 180.0) + step * 0.34;
                double radius = 3.0 * Math.sqrt(step) * 7.0;
                double x = cx + Math.cos(angle) * radius - (ww / 2.0);
                double y = cy + Math.sin(angle) * radius - (wh / 2.0);
                if (x < 4 || y < 4 || x + ww > width - 4 || y + wh > height - 4) continue;
                if (!intersects(placed, x, y, ww, wh, 4.0)) {
                    word.setLayoutX(x);
                    word.setLayoutY(y);
                    placed.add(new double[]{x, y, ww, wh});
                    done = true;
                    break;
                }
            }
            if (!done) {
                double fallbackX = Math.max(4, Math.min(width - ww - 4, cx - ww / 2.0));
                double fallbackY = Math.max(4, Math.min(height - wh - 4, cy - wh / 2.0));
                word.setLayoutX(fallbackX);
                word.setLayoutY(fallbackY);
                placed.add(new double[]{fallbackX, fallbackY, ww, wh});
            }
        }
    }

    private static boolean intersects(List<double[]> placed, double x, double y, double w, double h, double gap) {
        double ax1 = x - gap;
        double ay1 = y - gap;
        double ax2 = x + w + gap;
        double ay2 = y + h + gap;
        for (double[] p : placed) {
            double bx1 = p[0];
            double by1 = p[1];
            double bx2 = p[0] + p[2];
            double by2 = p[1] + p[3];
            if (ax1 < bx2 && ax2 > bx1 && ay1 < by2 && ay2 > by1) return true;
        }
        return false;
    }

    private static double fontSizeOf(Label l) {
        if (l == null || l.getFont() == null) return 12.0;
        return l.getFont().getSize();
    }

    private static String gdeltWordColor(String word) {
        String[] palette = {"#1f4e79", "#2f6b8f", "#7b5ea7", "#9b6b5a", "#6b7f4e", "#b05f8c", "#4f7b7d"};
        int idx = Math.abs(Objects.hashCode(word)) % palette.length;
        return palette[idx];
    }

    private boolean isDigestCandidateTopic(String t) {
        if (t == null) return false;
        String s = t.trim().toLowerCase(Locale.ROOT);
        // Require at least 5 characters — "iran", "gaza" etc. are 4 but survive; "war", "aid" filtered out
        if (s.length() < 5) return false;
        // Reject anything that's purely numeric (e.g. years from URLs)
        if (s.matches("\\d+")) return false;
        Set<String> generic = Set.of(
                // geography generics
                "world", "global", "international", "national", "local", "regional", "state", "city",
                "county", "district", "areas",
                // institution generics
                "government", "authorities", "official", "officials", "minister", "leader", "leaders",
                "police", "court", "courts", "military", "forces", "troops", "soldiers", "officers",
                "party", "parties", "union", "unions", "group", "groups",
                // media/content generics
                "news", "article", "articles", "story", "stories", "breaking", "latest", "update",
                "updates", "report", "reports", "video", "watch", "photo", "photos", "exclusive",
                "coverage", "analysis", "opinion", "editorial", "index", "today", "live",
                // people generics
                "people", "person", "public", "community", "family", "women", "workers", "residents",
                // temporal generics
                "weeks", "month", "months", "years", "daily", "season", "morning", "night", "weekend",
                // generic action words
                "plans", "talks", "votes", "makes", "works", "finds", "share", "click", "shows"
        );
        return !generic.contains(s);
    }

    private VBox buildDigestImageStrip(List<ArticleAnalysis> matches) {
        VBox section = new VBox(8);
        section.getStyleClass().add("digest-source");
        section.getChildren().add(digestLabel("Visual Snapshot", "digest-source-title"));

        FlowPane row = new FlowPane();
        row.setHgap(10);
        row.setVgap(10);
        row.getStyleClass().add("digest-image-row");

        List<ArticleAnalysis> withImages = matches.stream()
                .filter(a -> {
                    String url = digestImageUrl(a);
                    return url != null && !url.isBlank();
                })
                .limit(4)
                .toList();

        String forcedImage = digestImageField.getText() == null ? "" : digestImageField.getText().trim();
        if (!forcedImage.isBlank()) {
            row.getChildren().add(buildDigestImageCard(forcedImage, "Custom image", safe(digestCreditField.getText())));
        }

        for (ArticleAnalysis a : withImages) {
            String imageUrl = digestImageUrl(a);
            String caption = displaySource(a.source()) + " | " + safe(a.title());
            row.getChildren().add(buildDigestImageCard(imageUrl, caption, ""));
        }
        if (row.getChildren().isEmpty()) {
            section.getChildren().add(digestLabel("No images available for current matches.", "digest-line"));
        } else {
            section.getChildren().add(row);
        }
        return section;
    }

    private VBox buildConsensusSection(List<ArticleAnalysis> matches) {
        VBox section = new VBox(8);
        section.getStyleClass().add("digest-source");
        section.getChildren().add(digestLabel("Consensus Facts", "digest-source-title"));

        Map<String, Set<String>> topicSources = new LinkedHashMap<>();
        for (ArticleAnalysis a : matches) {
            if (a.topics() == null) continue;
            for (String raw : a.topics()) {
                if (raw == null || raw.isBlank()) continue;
                String key = raw.trim().toLowerCase(Locale.ROOT);
                topicSources.computeIfAbsent(key, k -> new LinkedHashSet<>()).add(displaySource(a.source()));
            }
        }

        List<Map.Entry<String, Set<String>>> consensus = topicSources.entrySet().stream()
                .filter(e -> e.getValue().size() >= 2)
                .sorted((a, b) -> {
                    int bySources = Integer.compare(b.getValue().size(), a.getValue().size());
                    if (bySources != 0) return bySources;
                    return a.getKey().compareToIgnoreCase(b.getKey());
                })
                .limit(6)
                .toList();

        if (consensus.isEmpty()) {
            section.getChildren().add(digestLabel("No strong cross-outlet overlap detected yet for this topic.", "digest-line"));
            return section;
        }

        for (Map.Entry<String, Set<String>> item : consensus) {
            String fact = capitalize(item.getKey()) + " — reported by " + String.join(", ", item.getValue());
            section.getChildren().add(digestLabel("• " + fact, "digest-line"));
        }
        return section;
    }

    private VBox buildNuanceSection(List<ArticleAnalysis> matches) {
        VBox section = new VBox(8);
        section.getStyleClass().add("digest-source");
        section.getChildren().add(digestLabel("Nuances And Angles", "digest-source-title"));

        Map<String, ArticleAnalysis> firstBySource = new LinkedHashMap<>();
        for (ArticleAnalysis a : matches) {
            String source = safe(a.source()).toLowerCase(Locale.ROOT);
            if (!firstBySource.containsKey(source)) firstBySource.put(source, a);
        }

        FlowPane cards = new FlowPane();
        cards.setHgap(10);
        cards.setVgap(10);

        for (ArticleAnalysis a : firstBySource.values().stream().limit(6).toList()) {
            VBox card = new VBox(6);
            card.getStyleClass().addAll("digest-nuance-card", sourceStyleClass(a.source()));
            card.setPrefWidth(300);
            card.setMinWidth(280);
            card.getChildren().add(digestLabel(displaySource(a.source()), "digest-source-title"));
            card.getChildren().add(digestLabel(firstSentence(a.sourceTake()), "digest-line"));
            cards.getChildren().add(card);
        }

        if (cards.getChildren().isEmpty()) {
            section.getChildren().add(digestLabel("No outlet-specific framing available for this topic.", "digest-line"));
        } else {
            section.getChildren().add(cards);
        }
        return section;
    }

    private VBox buildCoverageSection(List<ArticleAnalysis> matches) {
        VBox section = new VBox(8);
        section.getStyleClass().add("digest-source");
        section.getChildren().add(digestLabel("Representative Coverage", "digest-source-title"));

        for (ArticleAnalysis a : matches.stream().limit(8).toList()) {
            String line = displaySource(a.source()) + ": " + safe(a.title());
            section.getChildren().add(digestLabel("• " + line, "digest-line"));
            String quality = metadataQualityLine(a);
            if (!quality.isBlank()) {
                section.getChildren().add(digestLabel("  " + quality, "detail-meta"));
            }
        }
        return section;
    }

    private String digestImageUrl(ArticleAnalysis item) {
        if (item == null) return null;
        if (item.imageUrl() != null && !item.imageUrl().isBlank()) return item.imageUrl();
        if (item.url() == null || item.url().isBlank()) return null;
        String mapped = imageByUrl.get(item.url());
        return (mapped == null || mapped.isBlank()) ? null : mapped;
    }

    private VBox buildDigestImageCard(String imageUrl, String caption, String credit) {
        ImageView image = new ImageView();
        image.setFitWidth(260);
        image.setFitHeight(145);
        image.setPreserveRatio(true);
        image.setSmooth(true);
        image.setImage(new Image(imageUrl, true));

        VBox card = new VBox(6);
        card.getStyleClass().add("digest-image-card");
        card.setPrefWidth(268);
        card.getChildren().add(image);
        card.getChildren().add(digestLabel(caption, "digest-line"));
        if (credit != null && !credit.isBlank()) {
            card.getChildren().add(digestLabel("Credit: " + credit.trim(), "detail-meta"));
        }
        return card;
    }

    private static String firstSentence(String text) {
        if (text == null || text.isBlank()) return "";
        String trimmed = text.trim().replaceAll("\\s+", " ");
        int i = trimmed.indexOf(". ");
        if (i > 0) return trimmed.substring(0, i + 1);
        return trimmed.length() > 220 ? trimmed.substring(0, 220) + "…" : trimmed;
    }

    private static String capitalize(String text) {
        if (text == null || text.isBlank()) return "";
        String t = text.trim();
        if (t.isEmpty()) return t;
        return Character.toUpperCase(t.charAt(0)) + t.substring(1);
    }

    private static void setViewVisible(javafx.scene.Node node, boolean visible) {
        node.setVisible(visible);
        node.setManaged(visible);
    }

    private void triggerAutoRefreshIfNeeded() {
        LocalDate today = LocalDate.now();
        if (today.equals(lastAutoRefreshDate)) return;
        runDailyRefreshAndLoad(true);
    }

    private void startAutoRefreshScheduler() {
        if (autoRefreshScheduler != null) return;
        autoRefreshScheduler = Executors.newSingleThreadScheduledExecutor(r -> {
            Thread t = new Thread(r, "daily-refresh-check");
            t.setDaemon(true);
            return t;
        });

        // Schedule a daily GDELT digest email at 7:55 AM Eastern Time
        ZoneId est = ZoneId.of("America/New_York");
        ZonedDateTime now = ZonedDateTime.now(est);
        ZonedDateTime target = now.toLocalDate().atTime(LocalTime.of(7, 55)).atZone(est);
        if (!now.toLocalTime().isBefore(LocalTime.of(7, 55))) {
            target = target.plusDays(1);
        }
        long initialDelaySecs = Duration.between(ZonedDateTime.now(), target).toSeconds();
        autoRefreshScheduler.scheduleAtFixedRate(
                () -> Platform.runLater(this::sendScheduledMorningGdeltDigest),
                Math.max(1L, initialDelaySecs),
                24L * 60 * 60,
                TimeUnit.SECONDS
        );
    }

    private void sendScheduledMorningGdeltDigest() {
        int maxRows = Math.max(10000, parseInt(gdeltRowsField.getText(), 250000));
        Task<GdeltTopicsService.GdeltTopicsReport> task = new Task<>() {
            @Override
            protected GdeltTopicsService.GdeltTopicsReport call() throws Exception {
                return new GdeltTopicsService().fetchAndAnalyzeLatest(Path.of("data"), maxRows);
            }
        };
        task.setOnSucceeded(e -> {
            GdeltTopicsService.GdeltTopicsReport report = task.getValue();
            lastGdeltReport = report;
            List<String> topics = report.topTopics().stream()
                    .map(GdeltTopicsService.TopicCount::name)
                    .filter(this::isDigestCandidateTopic)
                    .limit(5)
                    .toList();
            if (topics.isEmpty()) return;
            digestResultBox.getChildren().clear();
            boolean append = false;
            for (String topic : topics) {
                buildDigestForTopic(topic, append);
                append = true;
            }
            currentDigestTopics.clear();
            currentDigestTopics.addAll(topics);
            digestEmailStatusLabel.setText("");
            maybeSendDigestsEmail(topics);
        });
        Thread t = new Thread(task, "scheduled-gdelt-digest");
        t.setDaemon(true);
        t.start();
    }

    private void runDailyRefreshAndLoad(boolean autoTriggered) {
        refreshNewsApiStatusLabel();
        if (!refreshInProgress.compareAndSet(false, true)) return;
        String apiKey = EnvVars.get("OPENAI_API_KEY", "OPENAI_KEY");
        if (apiKey == null || apiKey.isBlank()) {
            if (!autoTriggered) {
                statusLabel.setText("OPENAI_API_KEY missing. Loading existing data only.");
                loadData(true);
            }
            refreshInProgress.set(false);
            return;
        }
        setUiBusy(true, "Fetching today's articles...");
        Task<DailyRefreshResult> task = new Task<>() {
            @Override
            protected DailyRefreshResult call() throws Exception {
                updateProgress(-1, 1);
                LocalDate today = LocalDate.now();
                Set<SourceRegistry.Source> sourceEnums = new LinkedHashSet<>(List.of(
                        SourceRegistry.Source.BBC,
                        SourceRegistry.Source.AP,
                        SourceRegistry.Source.NPR,
                        SourceRegistry.Source.BLOOMBERG,
                        SourceRegistry.Source.GUARDIAN,
                        SourceRegistry.Source.FRANCE24,
                        SourceRegistry.Source.PROPUBLICA,
                        SourceRegistry.Source.CFR,
                        SourceRegistry.Source.FINANCIAL_TIMES
                ));
                Set<String> sourceIds = new LinkedHashSet<>(List.of("bbc", "ap", "npr", "bloomberg", "guardian", "france24", "propublica", "cfr", "ft"));
                updateMessage("Ingesting source feeds...");
                OutletIngestApp.IngestResult ingest = OutletIngestApp.run(
                        Path.of("data"),
                        today,
                        sourceEnums,
                        35,
                        false,
                        2,
                        new OutletIngestApp.ProgressListener() {
                            @Override
                            public void onSourceStart(String sourceId, int sourceIndex, int sourceTotal) {
                                updateMessage("Ingesting " + sourceId.toUpperCase(Locale.ROOT) + " (" + sourceIndex + "/" + sourceTotal + ")...");
                                updateProgress((sourceIndex - 1) * (35.0 / sourceTotal), 100.0);
                            }

                            @Override
                            public void onSourceComplete(String sourceId, int sourceIndex, int sourceTotal, int articleCount, Exception error) {
                                updateMessage("Ingested " + sourceId.toUpperCase(Locale.ROOT) + ": " + articleCount + " articles (" + sourceIndex + "/" + sourceTotal + ")");
                                updateProgress(sourceIndex * (35.0 / sourceTotal), 100.0);
                            }
                        }
                );
                updateProgress(35, 100);
                updateMessage("Analyzing ingested articles with OpenAI...");
                AtomicInteger plannedTotal = new AtomicInteger(0);
                AtomicInteger completedTotal = new AtomicInteger(0);
                Map<String, Integer> lastCompletedBySource = new HashMap<>();
                OutletAnalyzeApp.AnalyzeResult analyze = OutletAnalyzeApp.run(
                        Path.of("data"),
                        today,
                        sourceIds,
                        "gpt-4.1-mini",
                        true,
                        apiKey,
                        3,
                        new OutletAnalyzeApp.ProgressListener() {
                            @Override
                            public void onSourcePlanned(String source, int total) {
                                if (total <= 0) return;
                                plannedTotal.addAndGet(total);
                                updateMessage("Analyzing ingested articles with OpenAI... (0/" + plannedTotal.get() + ")");
                            }

                            @Override
                            public void onSourceProgress(String source, int completed, int total) {
                                int prior = lastCompletedBySource.getOrDefault(source, 0);
                                int delta = Math.max(0, completed - prior);
                                lastCompletedBySource.put(source, Math.max(prior, completed));
                                if (delta > 0) completedTotal.addAndGet(delta);
                                int planned = Math.max(1, plannedTotal.get());
                                int done = Math.min(completedTotal.get(), planned);
                                updateProgress(35.0 + (65.0 * done / planned), 100.0);
                                updateMessage("Analyzing ingested articles with OpenAI... (" + done + "/" + planned + ")");
                            }
                        }
                );
                updateProgress(100, 100);
                return new DailyRefreshResult(today, ingest, analyze);
            }
        };
        statusLabel.textProperty().bind(task.messageProperty());
        refreshProgressBar.progressProperty().unbind();
        refreshProgressBar.progressProperty().bind(task.progressProperty());
        refreshProgressBar.setVisible(true);
        refreshProgressBar.setManaged(true);
        task.setOnSucceeded(e -> {
            statusLabel.textProperty().unbind();
            refreshProgressBar.progressProperty().unbind();
            refreshProgressBar.setVisible(false);
            refreshProgressBar.setManaged(false);
            DailyRefreshResult r = task.getValue();
            lastAutoRefreshDate = r.date();
            statusLabel.setText(buildRefreshStatus(r));
            setUiBusy(false, null);
            loadData(true);
            refreshInProgress.set(false);
        });
        task.setOnFailed(e -> {
            statusLabel.textProperty().unbind();
            refreshProgressBar.progressProperty().unbind();
            refreshProgressBar.setVisible(false);
            refreshProgressBar.setManaged(false);
            String msg = task.getException() == null ? "Daily refresh failed." : safe(task.getException().getMessage());
            setUiBusy(false, "Refresh failed: " + msg + " Loading latest available data.");
            loadData(true);
            refreshInProgress.set(false);
        });
        Thread t = new Thread(task, "daily-refresh");
        t.setDaemon(true);
        t.start();
    }

    private void setUiBusy(boolean busy, String status) {
        if (loadButton != null) loadButton.setDisable(busy);
        if (searchButton != null) searchButton.setDisable(false);
        if (status != null) statusLabel.setText(status);
    }

    private void refreshNewsApiStatusLabel() {
        String key = EnvVars.get("NEWS_API_KEY", "NEWSAPI_KEY");
        if (key == null || key.isBlank()) {
            newsApiStatusLabel.setText("NewsAPI: disabled (set NEWS_API_KEY). Sources: bbc, ap, bloomberg, guardian, france24, propublica, ft");
            refreshSystemStatusTooltip();
            return;
        }
        newsApiStatusLabel.setText("NewsAPI: enabled (key detected). Sources: bbc, ap, bloomberg, guardian, france24, propublica, ft");
        refreshSystemStatusTooltip();
    }

    private void refreshSystemStatusTooltip() {
        String newsApiKey = EnvVars.get("NEWS_API_KEY", "NEWSAPI_KEY");
        String openAiKey = EnvVars.get("OPENAI_API_KEY", "OPENAI_KEY");
        String mailerKey = EnvVars.get("MAILERSEND_API_KEY", "MAILERSEND_TOKEN");
        String mailerFrom = EnvVars.get("MAILERSEND_FROM_EMAIL", "SEND_FROM_MAIL");
        String mailerTo = EnvVars.get("MAILERSEND_TO_EMAIL", "SEND_TO_MAIL");

        boolean newsApiEnabled = newsApiKey != null && !newsApiKey.isBlank();
        boolean openAiEnabled = openAiKey != null && !openAiKey.isBlank();
        boolean mailerEnabled = mailerKey != null && !mailerKey.isBlank()
                && mailerFrom != null && !mailerFrom.isBlank()
                && mailerTo != null && !mailerTo.isBlank();
        boolean gdeltLoaded = lastGdeltReport != null;

        long newsApiHits = outletMetaByUrl.values().stream()
                .filter(a -> "newsapi".equalsIgnoreCase(safe(a.titleSource()))
                        || "newsapi".equalsIgnoreCase(safe(a.publishedAtSource()))
                        || "newsapi".equalsIgnoreCase(safe(a.imageSource()))
                        || "newsapi".equalsIgnoreCase(safe(a.contentSource())))
                .count();

        StringBuilder sb = new StringBuilder();
        sb.append("System Status\n");
        sb.append("NewsAPI: ").append(newsApiEnabled ? "Enabled" : "Disabled");
        if (newsApiEnabled) sb.append(" | Metadata hits in loaded view: ").append(newsApiHits);
        sb.append("\n");
        sb.append("OpenAI: ").append(openAiEnabled ? "Enabled" : "Disabled");
        sb.append(" | Loaded analyzed articles: ").append(allItems.size()).append("\n");
        sb.append("MailerSend: ").append(mailerEnabled ? "Configured" : "Not configured").append("\n");
        sb.append("GDELT: ").append(gdeltLoaded ? ("Loaded (" + safe(lastGdeltReport.sourceFile()) + ")") : "Not loaded");
        systemStatusTooltip.setText(sb.toString());
    }

    private String buildRefreshStatus(DailyRefreshResult r) {
        String date = r.date().toString();
        String ingestBbc = String.valueOf(r.ingest().articlesPerSource().getOrDefault("bbc", 0));
        String ingestAp = String.valueOf(r.ingest().articlesPerSource().getOrDefault("ap", 0));
        String ingestNpr = String.valueOf(r.ingest().articlesPerSource().getOrDefault("npr", 0));
        String ingestBloomberg = String.valueOf(r.ingest().articlesPerSource().getOrDefault("bloomberg", 0));
        String ingestGuardian = String.valueOf(r.ingest().articlesPerSource().getOrDefault("guardian", 0));
        String ingestFrance24 = String.valueOf(r.ingest().articlesPerSource().getOrDefault("france24", 0));
        String ingestPropublica = String.valueOf(r.ingest().articlesPerSource().getOrDefault("propublica", 0));
        String ingestCfr = String.valueOf(r.ingest().articlesPerSource().getOrDefault("cfr", 0));
        String ingestFt = String.valueOf(r.ingest().articlesPerSource().getOrDefault("ft", 0));
        String analyzedBbc = String.valueOf(r.analyze().analyzedPerSource().getOrDefault("bbc", 0));
        String analyzedAp = String.valueOf(r.analyze().analyzedPerSource().getOrDefault("ap", 0));
        String analyzedNpr = String.valueOf(r.analyze().analyzedPerSource().getOrDefault("npr", 0));
        String analyzedBloomberg = String.valueOf(r.analyze().analyzedPerSource().getOrDefault("bloomberg", 0));
        String analyzedGuardian = String.valueOf(r.analyze().analyzedPerSource().getOrDefault("guardian", 0));
        String analyzedFrance24 = String.valueOf(r.analyze().analyzedPerSource().getOrDefault("france24", 0));
        String analyzedPropublica = String.valueOf(r.analyze().analyzedPerSource().getOrDefault("propublica", 0));
        String analyzedCfr = String.valueOf(r.analyze().analyzedPerSource().getOrDefault("cfr", 0));
        String analyzedFt = String.valueOf(r.analyze().analyzedPerSource().getOrDefault("ft", 0));
        return "Updated " + date
                + " | ingest: BBC " + ingestBbc + ", AP " + ingestAp + ", NPR " + ingestNpr + ", Bloomberg " + ingestBloomberg
                + ", Guardian " + ingestGuardian + ", France24 " + ingestFrance24 + ", ProPublica " + ingestPropublica + ", CFR " + ingestCfr + ", FT " + ingestFt
                + " | analyzed: BBC " + analyzedBbc + ", AP " + analyzedAp + ", NPR " + analyzedNpr + ", Bloomberg " + analyzedBloomberg
                + ", Guardian " + analyzedGuardian + ", France24 " + analyzedFrance24 + ", ProPublica " + analyzedPropublica + ", CFR " + analyzedCfr + ", FT " + analyzedFt;
    }

    private void loadData(boolean refreshDates) {
        allItems.clear();
        imageByUrl.clear();
        resolvedImageByArticleUrl.clear();
        outletMetaByUrl.clear();
        sourceDisplayName.clear();
        sourceDateUsed.clear();
        sourceDisplayName.put("bbc", "BBC");
        sourceDisplayName.put("ap", "AP");
        sourceDisplayName.put("npr", "NPR");
        sourceDisplayName.put("bloomberg", "Bloomberg");
        sourceDisplayName.put("guardian", "Guardian");
        sourceDisplayName.put("france24", "France24");
        sourceDisplayName.put("propublica", "ProPublica");
        sourceDisplayName.put("cfr", "CFR");
        sourceDisplayName.put("ft", "FT");
        if (refreshDates) {
            try {
                dates = listDates(Path.of("data", "analysis"));
            } catch (Exception ignored) {
                dates = List.of();
            }
        }
        int daysBack = Math.max(1, parseInt(daysBackField.getText(), 1));
        List<String> range = dates.stream().limit(daysBack).toList();
        Set<String> seenUrls = new LinkedHashSet<>();
        for (String d : range) {
            allItems.addAll(loadAnalysis(Path.of("data", "analysis"), d, seenUrls, sourceDateUsed));
            imageByUrl.putAll(loadOutletImages(Path.of("data", "outlets"), d));
            outletMetaByUrl.putAll(loadOutletMetadata(Path.of("data", "outlets"), d));
        }
        String today = LocalDate.now().toString();
        for (String source : List.of("bbc", "ap", "npr", "bloomberg", "guardian", "france24", "propublica", "cfr", "ft")) {
            String usedDate = sourceDateUsed.get(source);
            if (today.equals(usedDate)) continue;
            String fallback = findLatestNonEmptyAnalysisDate(Path.of("data", "analysis"), source, today);
            if (fallback == null || fallback.equals(usedDate)) continue;
            allItems.addAll(loadSourceAnalysis(Path.of("data", "analysis"), fallback, source, seenUrls));
            imageByUrl.putAll(loadOutletImages(Path.of("data", "outlets"), fallback));
            outletMetaByUrl.putAll(loadOutletMetadata(Path.of("data", "outlets"), fallback));
            sourceDateUsed.put(source, fallback);
            sourceDisplayName.put(source, source.toUpperCase(Locale.ROOT) + " (fallback: " + fallback + ")");
        }
        refreshSystemStatusTooltip();
        refreshList();
    }

    private void refreshList() {
        activeQuery = searchField.getText() == null ? "" : searchField.getText().trim();
        List<ArticleAnalysis> sourceFiltered = allItems.stream()
                .filter(this::matchesSource)
                .collect(Collectors.toList());
        List<ArticleAnalysis> filtered = allItems.stream()
                .filter(this::matchesSource)
                .filter(a -> matchesQuery(a, activeQuery))
                .collect(Collectors.toList());
        listView.getItems().setAll(filtered);
        if (!filtered.isEmpty()) {
            listView.getSelectionModel().selectFirst();
        } else {
            showDetail(null);
        }
        if (!statusLabel.textProperty().isBound()) {
            String queryPart = activeQuery.isBlank() ? "" : " for \"" + activeQuery + "\"";
            String noDataHint = sourceFiltered.isEmpty()
                    ? " | no analyzed items for selected outlets/date window"
                    : "";
            statusLabel.setText("Showing " + filtered.size() + " / " + sourceFiltered.size() + " articles" + queryPart + noDataHint);
        }
    }

    private String resolveImageUrl(ArticleAnalysis item) {
        String imageUrl = item.imageUrl();
        if (imageUrl != null && !imageUrl.isBlank()) return imageUrl;

        String articleUrl = item.url();
        if (articleUrl == null || articleUrl.isBlank()) return null;

        imageUrl = imageByUrl.get(articleUrl);
        if (imageUrl != null && !imageUrl.isBlank()) return imageUrl;

        if (resolvedImageByArticleUrl.containsKey(articleUrl)) {
            String cached = resolvedImageByArticleUrl.get(articleUrl);
            return cached == null || cached.isBlank() ? null : cached;
        }

        String fetched = fetchImageUrlFromArticle(articleUrl);
        resolvedImageByArticleUrl.put(articleUrl, fetched == null ? "" : fetched);
        return fetched;
    }

    private static Image fetchImage(String imageUrl) throws Exception {
        HttpRequest req = HttpRequest.newBuilder(URI.create(imageUrl))
                .timeout(Duration.ofSeconds(20))
                .header("User-Agent", "Mozilla/5.0 (Macintosh; Intel Mac OS X)")
                .header("Accept", "image/avif,image/webp,image/apng,image/*,*/*;q=0.8")
                .GET()
                .build();
        HttpResponse<byte[]> resp = HTTP.send(req, HttpResponse.BodyHandlers.ofByteArray());
        if (resp.statusCode() < 200 || resp.statusCode() >= 300 || resp.body() == null || resp.body().length == 0) {
            return null;
        }
        return new Image(new ByteArrayInputStream(resp.body()));
    }

    private static String fetchImageUrlFromArticle(String articleUrl) {
        try {
            HttpRequest req = HttpRequest.newBuilder(URI.create(articleUrl))
                    .timeout(Duration.ofSeconds(15))
                    .header("User-Agent", "Mozilla/5.0 (Macintosh; Intel Mac OS X)")
                    .header("Accept", "text/html,application/xhtml+xml")
                    .GET()
                    .build();
            HttpResponse<String> resp = HTTP.send(req, HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
            if (resp.statusCode() < 200 || resp.statusCode() >= 300 || resp.body() == null || resp.body().isBlank()) {
                return null;
            }
            org.jsoup.nodes.Document doc = org.jsoup.Jsoup.parse(resp.body(), articleUrl);
            String imageUrl = extractMeta(doc, "property", "og:image");
            if (imageUrl == null || imageUrl.isBlank()) imageUrl = extractMeta(doc, "name", "twitter:image");
            if (imageUrl == null || imageUrl.isBlank()) imageUrl = extractMeta(doc, "property", "og:image:url");
            return imageUrl == null || imageUrl.isBlank() ? null : imageUrl.trim();
        } catch (Exception e) {
            return null;
        }
    }

    private static String extractMeta(org.jsoup.nodes.Document doc, String attr, String value) {
        var el = doc.selectFirst("meta[" + attr + "=\"" + value + "\"]");
        if (el == null) return null;
        return el.attr("content");
    }

    private void drawBiasReliabilityChart(ArticleAnalysis item) {
        GraphicsContext gc = biasReliabilityCanvas.getGraphicsContext2D();
        double w = Math.max(180, biasReliabilityCanvas.getWidth());
        double h = Math.max(120, biasReliabilityCanvas.getHeight());
        gc.clearRect(0, 0, w, h);

        gc.setFill(Color.rgb(14, 36, 63, 0.75));
        gc.fillRoundRect(0, 0, w, h, 14, 14);

        double left = 42;
        double right = w - 18;
        double top = 14;
        double bottom = h - 28;
        double plotW = right - left;
        double plotH = bottom - top;

        gc.setStroke(Color.rgb(116, 162, 214, 0.35));
        gc.setLineWidth(1.0);
        for (int i = 1; i <= 3; i++) {
            double y = top + (plotH * i / 4.0);
            gc.strokeLine(left, y, right, y);
        }
        for (int i = 1; i <= 3; i++) {
            double x = left + (plotW * i / 4.0);
            gc.strokeLine(x, top, x, bottom);
        }

        gc.setStroke(Color.rgb(136, 196, 255, 0.75));
        gc.setLineWidth(1.2);
        gc.strokeLine(left, bottom, right, bottom);
        gc.strokeLine(left, top, left, bottom);

        gc.setFill(Color.rgb(181, 213, 247, 0.92));
        gc.fillText("Left", left - 6, bottom + 17);
        gc.fillText("Center", left + (plotW * 0.5) - 15, bottom + 17);
        gc.fillText("Right", right - 26, bottom + 17);
        gc.fillText("Low", 10, bottom + 4);
        gc.fillText("High", 8, top + 5);

        if (item == null) return;

        double bias = item.biasScore() != null ? item.biasScore() : biasToScore(item.biasLabel());
        double reliability = item.reliabilityScore() != null ? item.reliabilityScore() : reliabilityScore(item);

        double x = left + ((bias + 1.0) / 2.0) * plotW;
        double y = bottom - reliability * plotH;

        gc.setStroke(Color.rgb(114, 190, 255, 0.65));
        gc.setLineWidth(1.3);
        gc.strokeLine(left + plotW * 0.5, bottom, x, y);

        gc.setFill(Color.rgb(125, 209, 255, 0.95));
        gc.fillOval(x - 6, y - 6, 12, 12);
        gc.setStroke(Color.rgb(220, 244, 255, 0.95));
        gc.setLineWidth(1);
        gc.strokeOval(x - 6, y - 6, 12, 12);

        gc.setFill(Color.rgb(213, 234, 255, 0.95));
        gc.fillText(String.format(Locale.US, "R %.0f%%", reliability * 100.0), x + 10, y - 6);
    }

    private static double biasToScore(String biasLabel) {
        if (biasLabel == null) return 0.0;
        return switch (biasLabel.trim().toLowerCase(Locale.ROOT)) {
            case "left" -> -1.0;
            case "lean left" -> -0.5;
            case "center" -> 0.0;
            case "lean right" -> 0.5;
            case "right" -> 1.0;
            case "mixed", "unclear" -> 0.0;
            default -> 0.0;
        };
    }

    private static double reliabilityScore(ArticleAnalysis item) {
        double sourceBase = switch (safe(item.source()).toLowerCase(Locale.ROOT)) {
            case "ap" -> 0.82;
            case "bbc" -> 0.79;
            case "npr" -> 0.77;
            case "bloomberg" -> 0.81;
            case "guardian" -> 0.80;
            case "france24" -> 0.76;
            case "propublica" -> 0.84;
            case "cfr" -> 0.78;
            case "ft" -> 0.81;
            default -> 0.70;
        };
        double biasAdj = switch (safe(item.biasLabel()).toLowerCase(Locale.ROOT)) {
            case "center" -> 0.08;
            case "lean left", "lean right" -> -0.03;
            case "left", "right" -> -0.08;
            case "mixed" -> -0.05;
            case "unclear" -> -0.12;
            default -> -0.08;
        };
        double out = sourceBase + biasAdj;
        if (out < 0.35) return 0.35;
        if (out > 0.95) return 0.95;
        return out;
    }

    private boolean matchesSource(ArticleAnalysis a) {
        return ("bbc".equals(a.source()) && bbcBox.isSelected())
                || ("ap".equals(a.source()) && apBox.isSelected())
                || ("npr".equals(a.source()) && nprBox.isSelected())
                || ("bloomberg".equals(a.source()) && bloombergBox.isSelected())
                || ("guardian".equals(a.source()) && guardianBox.isSelected())
                || ("france24".equals(a.source()) && france24Box.isSelected())
                || ("propublica".equals(a.source()) && propublicaBox.isSelected())
                || ("cfr".equals(a.source()) && cfrBox.isSelected())
                || ("ft".equals(a.source()) && ftBox.isSelected());
    }

    private static boolean matchesQuery(ArticleAnalysis a, String q) {
        if (q == null || q.isBlank()) return true;
        String hay = normalizeText(String.join(" ",
                safe(a.title()),
                safe(a.summary()),
                safe(a.sourceTake()),
                String.join(" ", a.topics() == null ? List.of() : a.topics())
        ));
        String needle = normalizeText(q);
        return hay.contains(needle);
    }

    private static boolean fuzzyMatch(String topic, ArticleAnalysis a) {
        String needle = normalizeText(topic);
        String hay = normalizeText(String.join(" ",
                safe(a.title()),
                safe(a.summary()),
                safe(a.sourceTake()),
                String.join(" ", a.topics() == null ? List.of() : a.topics())
        ));
        if (hay.contains(needle)) return true;
        Set<String> nTokens = Arrays.stream(needle.split(" "))
                .map(String::trim)
                .filter(t -> t.length() >= 4)
                .collect(Collectors.toCollection(LinkedHashSet::new));
        Set<String> hTokens = Arrays.stream(hay.split(" "))
                .map(String::trim)
                .filter(t -> t.length() >= 4)
                .collect(Collectors.toCollection(LinkedHashSet::new));
        if (nTokens.isEmpty()) return false;

        int matchedTokens = 0;
        for (String n : nTokens) {
            if (hTokens.contains(n)) {
                matchedTokens++;
                continue;
            }
            boolean nearPrefix = false;
            if (n.length() >= 6) {
                for (String h : hTokens) {
                    if (h.length() < 6) continue;
                    if (Math.abs(h.length() - n.length()) > 2) continue;
                    if (h.startsWith(n) || n.startsWith(h)) {
                        nearPrefix = true;
                        break;
                    }
                }
            }
            if (nearPrefix) matchedTokens++;
        }
        int required = (nTokens.size() == 1) ? 1 : Math.max(1, (int) Math.ceil(nTokens.size() * 0.6));
        return matchedTokens >= required;
    }

    private static List<String> listDates(Path baseDir) throws Exception {
        if (!Files.exists(baseDir)) return List.of();
        try (var stream = Files.list(baseDir)) {
            return stream
                    .filter(Files::isDirectory)
                    .map(p -> p.getFileName().toString())
                    .sorted(Comparator.reverseOrder())
                    .toList();
        }
    }

    private String displaySource(String sourceId) {
        if (sourceId == null) return "";
        return sourceDisplayName.getOrDefault(sourceId, sourceId.toUpperCase(Locale.ROOT));
    }

    private static List<ArticleAnalysis> loadAnalysis(Path baseDir, String date, Set<String> seenUrls, Map<String, String> sourceDateUsed) {
        try {
            List<ArticleAnalysis> out = new ArrayList<>();
            out.addAll(loadSourceAnalysis(baseDir, date, "bbc", seenUrls));
            out.addAll(loadSourceAnalysis(baseDir, date, "ap", seenUrls));
            out.addAll(loadSourceAnalysis(baseDir, date, "npr", seenUrls));
            out.addAll(loadSourceAnalysis(baseDir, date, "bloomberg", seenUrls));
            out.addAll(loadSourceAnalysis(baseDir, date, "guardian", seenUrls));
            out.addAll(loadSourceAnalysis(baseDir, date, "france24", seenUrls));
            out.addAll(loadSourceAnalysis(baseDir, date, "propublica", seenUrls));
            out.addAll(loadSourceAnalysis(baseDir, date, "cfr", seenUrls));
            out.addAll(loadSourceAnalysis(baseDir, date, "ft", seenUrls));
            if (out.stream().anyMatch(a -> "bbc".equals(a.source()))) sourceDateUsed.putIfAbsent("bbc", date);
            if (out.stream().anyMatch(a -> "ap".equals(a.source()))) sourceDateUsed.putIfAbsent("ap", date);
            if (out.stream().anyMatch(a -> "npr".equals(a.source()))) sourceDateUsed.putIfAbsent("npr", date);
            if (out.stream().anyMatch(a -> "bloomberg".equals(a.source()))) sourceDateUsed.putIfAbsent("bloomberg", date);
            if (out.stream().anyMatch(a -> "guardian".equals(a.source()))) sourceDateUsed.putIfAbsent("guardian", date);
            if (out.stream().anyMatch(a -> "france24".equals(a.source()))) sourceDateUsed.putIfAbsent("france24", date);
            if (out.stream().anyMatch(a -> "propublica".equals(a.source()))) sourceDateUsed.putIfAbsent("propublica", date);
            if (out.stream().anyMatch(a -> "cfr".equals(a.source()))) sourceDateUsed.putIfAbsent("cfr", date);
            if (out.stream().anyMatch(a -> "ft".equals(a.source()))) sourceDateUsed.putIfAbsent("ft", date);
            return out;
        } catch (Exception e) {
            return List.of();
        }
    }

    private static List<ArticleAnalysis> loadSourceAnalysis(Path baseDir, String date, String source, Set<String> seenUrls) {
        try {
            Path p = baseDir.resolve(date).resolve(source + ".jsonl");
            if (!Files.exists(p)) return List.of();
            List<ArticleAnalysis> out = new ArrayList<>();
            try (BufferedReader br = Files.newBufferedReader(p, StandardCharsets.UTF_8)) {
                String line;
                while ((line = br.readLine()) != null) {
                    if (line.isBlank()) continue;
                    ArticleAnalysis a = MAPPER.readValue(line, ArticleAnalysis.class);
                    if (a.url() == null || a.url().isBlank()) continue;
                    if (seenUrls.add(a.url())) out.add(a);
                }
            }
            return out;
        } catch (Exception e) {
            return List.of();
        }
    }

    static String findLatestNonEmptyAnalysisDate(Path baseDir, String source, String beforeOrEqualDate) {
        try {
            List<String> ds = listDates(baseDir);
            for (String d : ds) {
                if (d.compareTo(beforeOrEqualDate) > 0) continue;
                Path p = baseDir.resolve(d).resolve(source + ".jsonl");
                if (!Files.exists(p)) continue;
                if (Files.size(p) > 0L) return d;
            }
        } catch (Exception ignored) {
        }
        return null;
    }

    private static Map<String, String> loadOutletImages(Path outletsBaseDir, String date) {
        Map<String, String> out = new HashMap<>();
        try {
            Path dir = outletsBaseDir.resolve(date);
            List<Path> files = List.of(
                    dir.resolve("bbc.jsonl"),
                    dir.resolve("ap.jsonl"),
                    dir.resolve("npr.jsonl"),
                    dir.resolve("bloomberg.jsonl"),
                    dir.resolve("guardian.jsonl"),
                    dir.resolve("france24.jsonl"),
                    dir.resolve("propublica.jsonl"),
                    dir.resolve("cfr.jsonl"),
                    dir.resolve("ft.jsonl")
            );
            for (Path p : files) {
                if (!Files.exists(p)) continue;
                try (BufferedReader br = Files.newBufferedReader(p, StandardCharsets.UTF_8)) {
                    String line;
                    while ((line = br.readLine()) != null) {
                        if (line.isBlank()) continue;
                        OutletArticle a = MAPPER.readValue(line, OutletArticle.class);
                        if (a.url() == null || a.url().isBlank()) continue;
                        if (a.imageUrl() == null || a.imageUrl().isBlank()) continue;
                        out.putIfAbsent(a.url(), a.imageUrl());
                    }
                }
            }
        } catch (Exception ignored) {
            // image fallback is optional
        }
        return out;
    }

    private static Map<String, OutletArticle> loadOutletMetadata(Path outletsBaseDir, String date) {
        Map<String, OutletArticle> out = new HashMap<>();
        try {
            Path dir = outletsBaseDir.resolve(date);
            List<Path> files = List.of(
                    dir.resolve("bbc.jsonl"),
                    dir.resolve("ap.jsonl"),
                    dir.resolve("npr.jsonl"),
                    dir.resolve("bloomberg.jsonl"),
                    dir.resolve("guardian.jsonl"),
                    dir.resolve("france24.jsonl"),
                    dir.resolve("propublica.jsonl"),
                    dir.resolve("cfr.jsonl"),
                    dir.resolve("ft.jsonl")
            );
            for (Path p : files) {
                if (!Files.exists(p)) continue;
                try (BufferedReader br = Files.newBufferedReader(p, StandardCharsets.UTF_8)) {
                    String line;
                    while ((line = br.readLine()) != null) {
                        if (line.isBlank()) continue;
                        OutletArticle a = MAPPER.readValue(line, OutletArticle.class);
                        if (a.url() == null || a.url().isBlank()) continue;
                        out.putIfAbsent(a.url(), a);
                    }
                }
            }
        } catch (Exception ignored) {
            // metadata fallback is optional
        }
        return out;
    }

    private static int parseInt(String raw, int fallback) {
        try {
            return Integer.parseInt(raw.trim());
        } catch (Exception e) {
            return fallback;
        }
    }

    private static String normalizeText(String s) {
        return (s == null ? "" : s)
                .toLowerCase()
                .replaceAll("[^a-z0-9\\s]", " ")
                .replaceAll("\\s+", " ")
                .trim();
    }

    private static String safe(String s) {
        return s == null ? "" : s;
    }

    private OutletArticle metadataFor(ArticleAnalysis item) {
        if (item == null || item.url() == null || item.url().isBlank()) return null;
        return outletMetaByUrl.get(item.url());
    }

    private void renderMetadataBadges(ArticleAnalysis item) {
        detailMetaBadges.getChildren().clear();
        OutletArticle m = metadataFor(item);
        if (m == null) return;
        addMetadataBadge("Title: " + shortSourceLabel(sourceOrLegacy(m.titleSource(), m.title() != null && !m.title().isBlank())));
        addMetadataBadge("Date: " + shortSourceLabel(sourceOrLegacy(m.publishedAtSource(), m.publishedAt() != null)));
        addMetadataBadge("Image: " + shortSourceLabel(sourceOrLegacy(m.imageSource(), m.imageUrl() != null && !m.imageUrl().isBlank())));
        addMetadataBadge("Content: " + shortSourceLabel(sourceOrLegacy(m.contentSource(), m.content() != null && !m.content().isBlank())));
        if (m.metadataConfidence() != null && !m.metadataConfidence().isBlank()) {
            addMetadataBadge("Quality: " + m.metadataConfidence().toUpperCase(Locale.ROOT));
        }
    }

    private void addMetadataBadge(String text) {
        Label badge = new Label(text);
        badge.getStyleClass().add("metadata-badge");
        detailMetaBadges.getChildren().add(badge);
    }

    private String metadataQualityLine(ArticleAnalysis item) {
        OutletArticle m = metadataFor(item);
        if (m == null) return "";
        String quality = safe(m.metadataConfidence()).toUpperCase(Locale.ROOT);
        String image = shortSourceLabel(sourceOrLegacy(m.imageSource(), m.imageUrl() != null && !m.imageUrl().isBlank()));
        String date = shortSourceLabel(sourceOrLegacy(m.publishedAtSource(), m.publishedAt() != null));
        if (quality.isBlank() && image.isBlank() && date.isBlank()) return "";
        return "metadata: " + (quality.isBlank() ? "N/A" : quality) + " | image " + image + " | date " + date;
    }

    private static String sourceOrLegacy(String explicitSource, boolean hasFieldValue) {
        if (explicitSource != null && !explicitSource.isBlank()) return explicitSource;
        return hasFieldValue ? "legacy" : "none";
    }

    private static String shortSourceLabel(String source) {
        if (source == null || source.isBlank()) return "N/A";
        return switch (source.trim().toLowerCase(Locale.ROOT)) {
            case "newsapi" -> "NAPI";
            case "extractor" -> "Extractor";
            case "feed" -> "Feed";
            case "legacy" -> "Legacy";
            case "none" -> "N/A";
            default -> capitalize(source);
        };
    }

    private List<ArticleAnalysis> prioritizeDigestMatches(List<ArticleAnalysis> matches) {
        if (matches == null || matches.isEmpty()) return List.of();
        return matches.stream()
                .sorted(Comparator.<ArticleAnalysis>comparingInt(this::digestPriorityScore).reversed()
                        .thenComparing(ArticleAnalysis::publishedAt, Comparator.nullsLast(Comparator.reverseOrder())))
                .toList();
    }

    private int digestPriorityScore(ArticleAnalysis item) {
        int score = 0;
        String img = digestImageUrl(item);
        if (img != null && !img.isBlank()) score += 6;
        OutletArticle m = metadataFor(item);
        if (m != null) {
            String q = safe(m.metadataConfidence()).toLowerCase(Locale.ROOT);
            if ("high".equals(q)) score += 5;
            else if ("medium".equals(q)) score += 3;
            if (!"newsapi".equalsIgnoreCase(m.titleSource())) score += 1;
            if (!"newsapi".equalsIgnoreCase(m.contentSource())) score += 1;
        }
        return score;
    }

    private static String sourceStyleClass(String sourceId) {
        if (sourceId == null || sourceId.isBlank()) return "source-unknown";
        return "source-" + sourceId.trim().toLowerCase(Locale.ROOT).replaceAll("[^a-z0-9_-]", "");
    }

    private static HBox labeled(String label, Control field) {
        VBox box = new VBox(4, new Label(label), field);
        box.getStyleClass().add("labeled-field");
        return new HBox(box);
    }

    private class CompactCell extends ListCell<ArticleAnalysis> {
        private final VBox root = new VBox(4);
        private final Label title = new Label();
        private final Label meta = new Label();
        private final Tooltip titleTooltip = new Tooltip();

        CompactCell() {
            title.getStyleClass().add("card-title");
            title.setWrapText(false);
            title.setMaxWidth(Double.MAX_VALUE);
            title.setTextOverrun(OverrunStyle.ELLIPSIS);
            meta.getStyleClass().add("card-meta");
            meta.setWrapText(false);
            meta.setTextOverrun(OverrunStyle.ELLIPSIS);
            root.getStyleClass().add("analysis-card");
            root.setPadding(new Insets(8));
            root.setFillWidth(true);
            root.prefWidthProperty().bind(listView.widthProperty().subtract(28));
            root.maxWidthProperty().bind(listView.widthProperty().subtract(28));
            title.maxWidthProperty().bind(root.widthProperty().subtract(4));
            meta.maxWidthProperty().bind(root.widthProperty().subtract(4));
            root.getChildren().addAll(title, meta);
        }

        @Override
        protected void updateItem(ArticleAnalysis item, boolean empty) {
            super.updateItem(item, empty);
            if (empty || item == null) {
                setGraphic(null);
                setTooltip(null);
            } else {
                root.getStyleClass().removeIf(c -> c.startsWith("source-"));
                root.getStyleClass().add(sourceStyleClass(item.source()));
                title.setText(safe(item.title()));
                String topics = item.topics() == null ? "" : item.topics().stream().limit(2).collect(Collectors.joining(", "));
                meta.setText(displaySource(item.source()) + " | " + topics);
                titleTooltip.setText(safe(item.title()));
                setTooltip(titleTooltip);
                setGraphic(root);
            }
        }
    }

    private record DailyRefreshResult(
            LocalDate date,
            OutletIngestApp.IngestResult ingest,
            OutletAnalyzeApp.AnalyzeResult analyze
    ) {}
}
