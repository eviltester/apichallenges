package uk.co.compendiumdev.challenge;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import uk.co.compendiumdev.challenge.apimodel.ChallengeApiModel;
import uk.co.compendiumdev.challenge.challengers.Challengers;
import uk.co.compendiumdev.challenge.logging.ApiChallengesLogging;
import uk.co.compendiumdev.challenge.logging.MemoryDiagnosticsLogger;
import uk.co.compendiumdev.thingifier.Thingifier;
import uk.co.compendiumdev.thingifier.adapter.httpserver.MainImplementation;
import uk.co.compendiumdev.thingifier.adapter.httpserver.ThingifierHttpApiRoutings;
import uk.co.compendiumdev.thingifier.core.repository.ThingStoreProviderConfig;

public class ChallengeMain {

    static ChallengeRouteHandler challenger;
    static MainImplementation app;
    static MemoryDiagnosticsLogger memoryDiagnostics;

    public static void main(String[] args) {

        ApiChallengesLogging.configureConsoleLogging();

        Logger logger = LoggerFactory.getLogger(ChallengeMain.class);

        logger.info("Starting Challenger");

        app = new MainImplementation();
        ThingStoreProviderConfig repositoryConfig = ThingStoreProviderConfig.fromArgs(args);
        logger.info("Using Thingifier repository {}", repositoryConfig.describe());
        Thingifier thingifier = new ChallengeApiModel().get(repositoryConfig.createProvider());
        app.registerModel("challengeapi", thingifier);

        // add any additional thingifier configurations here if more needed than model has defined
        app.setDefaultsFromArgs(args);

        app.configurePortAndDefaultRoutes();
        app.setupBuiltInConfigurableRoutes();

        new IndexNowRouteHandler().configureRoutes();

        // create a default configuration class which we pass into the ChallengeRouteHandler and
        // configure via args
        ChallengerConfig config = new ChallengerConfig();
        config.setSimulationRepositoryFromArgs(args);
        config.setShoppingCartBugModeFromArgs(args);
        logger.info(
                "Using Simulation repository {}",
                config.getSimulationRepositoryConfig().describe());
        logger.info("Using Shopping Cart bug mode {}", config.getShoppingCartBugMode());

        for (String arg : args) {
            if (arg.toLowerCase().startsWith("-multiplayer")
                    || arg.toLowerCase().startsWith("-multiuser")) {
                logger.info("Running in multiplayer mode");
                config.setToMultiPlayerMode();
            }

            if (arg.toLowerCase().startsWith("-cloudstorage")) {
                logger.info("Setting persistence mechanism to cloud");
                config.setToCloudPersistenceMode();
            }

            if (arg.toLowerCase().startsWith("-guikeepalive")) {
                logger.info("Setting GUI to keep session alive through XHR");
                config.setGuiToKeepSessionAlive();
            }

            if (arg.toLowerCase().startsWith("-memory")
                    || arg.toLowerCase().startsWith("-nostorage")) {
                logger.info("Setting persistence mechanism to no persistence");
                config.setToNoPersistenceMode();
            }

            if (arg.toLowerCase().startsWith("-enableadminapi")) {
                logger.info("Enabling Admin Api");
                config.enableAdminApi();
            }

            if (arg.toLowerCase().startsWith("-unlimitedtodos")) {
                // remove the limit on number of todos
                logger.info("Enabling Unlimited TODO Instances");
                thingifier.getDefinitionNamed("todo").setNoMaxInstanceLimit();
            }
        }

        thingifier.apiConfig().setApiToAllowRobotsIndexingResponses(false);
        thingifier.apiConfig().setSupportsMultipleDatabases(true);

        app.chooseThingifier();
        // can set profile by adding more configs, or just
        // app.setProfileToUse(aProfile)
        app.configureThingifierWithProfile();

        // setup routes required for challenges
        challenger = new ChallengeRouteHandler(thingifier, app.getApiDefn(), config);

        app.setupDefaultGui();
        app.getGuiManagement().setCanonicalHost("https://apichallenges.com");
        app.getGuiManagement()
                .appendToCustomHeadContent(
                        """
        <link rel="apple-touch-icon" sizes="180x180" href="/favicon/apple-touch-icon.png">
        <link rel="icon" type="image/png" sizes="32x32" href="/favicon/favicon-32x32.png">
        <link rel="icon" type="image/png" sizes="16x16" href="/favicon/favicon-16x16.png">
        <link rel="manifest" href="/favicon/site.webmanifest">
        <link rel="stylesheet" href="%s">
        <link rel="stylesheet" href="%s">
        <script>
        (function(){
            const themes = ['clean-docs', 'learning-platform', 'dark-lab'];
            const systemTheme = window.matchMedia && window.matchMedia('(prefers-color-scheme: dark)').matches ? 'dark-lab' : 'clean-docs';
            let theme = systemTheme;
            try {
                const storedTheme = localStorage.getItem('apichallenges-css-theme');
                if (themes.includes(storedTheme)) {
                    theme = storedTheme;
                }
            } catch (error) {
                theme = systemTheme;
            }
            document.documentElement.setAttribute('data-theme', theme);
        })();
        </script>
            <link rel="stylesheet" href="%s">
            <script src="%s" defer></script>
            <script src="%s" defer></script>
            <script src="%s" defer></script>
                """
                                .formatted(
                                        AssetVersion.versionedPath("/css/toc.css"),
                                        AssetVersion.versionedPath("/css/content.css"),
                                        AssetVersion.versionedPath("/css/theme-experiments.css"),
                                        AssetVersion.versionedPath("/js/theme-switcher.js"),
                                        AssetVersion.versionedPath("/js/api-live-request.js"),
                                        AssetVersion.versionedPath(
                                                "/js/api-docs-live-request.js")));
        app.getGuiManagement()
                .appendToCustomHeadContent(PlausibleAnalyticsHead.fromEnvironment().asHtml());

        challenger.setupGui(app.getGuiManagement());
        challenger.configureRoutes();
        CdnCachePolicy.install();

        if (challenger.isSinglePlayerMode()) {
            logger.info("Running in Single User Mode");
            challenger
                    .getThingifier()
                    .ensureCreatedAndPopulatedInstanceDatabaseNamed(Challengers.SINGLE_PLAYER_GUID);
        }

        app.getApiDefn().setPathPrefix("//__apichallenges_internal");

        final ThingifierHttpApiRoutings restServer = app.configureRestServer();
        app.addBuiltInArgConfiguredHooks();
        challenger.addHooks(restServer);
        app.startHttpServer();
        memoryDiagnostics =
                MemoryDiagnosticsLogger.start(challenger.getChallengers(), System.getenv());
    }

    public static ChallengeRouteHandler getChallenger() {
        return challenger;
    }

    public static void stop() {
        if (memoryDiagnostics != null) {
            memoryDiagnostics.close();
        }
        if (challenger != null) {
            challenger.close();
        }
        if (app != null) {
            app.close();
        }
        challenger = null;
        app = null;
        memoryDiagnostics = null;
    }
}
