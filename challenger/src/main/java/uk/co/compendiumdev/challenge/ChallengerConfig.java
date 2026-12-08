package uk.co.compendiumdev.challenge;

import java.nio.file.Path;
import java.nio.file.Paths;
import java.time.Duration;
import java.util.Map;
import org.slf4j.LoggerFactory;
import uk.co.compendiumdev.challenge.persistence.PersistenceLayer;
import uk.co.compendiumdev.challenge.practicemodes.shoppingcart.ShoppingCartBugMode;
import uk.co.compendiumdev.thingifier.core.repository.ThingStoreProviderConfig;

public class ChallengerConfig {

    public static final String ARG_SIM_REPOSITORY = "-sim-repository";
    public static final String ARG_SIM_SQLITE_MEMORY = "-sim-sqlite-memory";
    public static final String ARG_SIM_SQLITE_DIRECTORY = "-sim-sqlite-directory";
    public static final String DEFAULT_SIM_SQLITE_DIRECTORY = "thingifier-sim-sqlite";
    public static final String SESSION_CLEANUP_INTERVAL_ENV =
            "API_CHALLENGES_SESSION_CLEANUP_INTERVAL_MINUTES";
    private static final Duration DEFAULT_SESSION_CLEANUP_INTERVAL = Duration.ofMinutes(10);

    public boolean single_player_mode = true;
    public boolean isAdminApiEnabled = false;
    public boolean guiStayAlive = false;
    public PersistenceLayer persistenceLayer =
            new PersistenceLayer(PersistenceLayer.StorageType.LOCAL);
    private ThingStoreProviderConfig simulationRepositoryConfig =
            defaultSimulationRepositoryConfig();
    private ShoppingCartBugMode shoppingCartBugMode = ShoppingCartBugMode.CLASSIC;

    public static ThingStoreProviderConfig defaultSimulationRepositoryConfig() {
        return new ThingStoreProviderConfig(
                ThingStoreProviderConfig.DEFAULT_REPOSITORY_MODE,
                Paths.get(DEFAULT_SIM_SQLITE_DIRECTORY));
    }

    public void setSimulationRepositoryFromArgs(final String[] args) {
        String repositoryMode = ThingStoreProviderConfig.DEFAULT_REPOSITORY_MODE;
        if (hasArg(args, ARG_SIM_SQLITE_MEMORY)) {
            repositoryMode = "sqlite-memory";
        } else {
            String configuredMode = argValue(args, ARG_SIM_REPOSITORY);
            if (configuredMode != null && !configuredMode.trim().isEmpty()) {
                repositoryMode = configuredMode;
            }
        }

        String sqliteDirectory = argValue(args, ARG_SIM_SQLITE_DIRECTORY);
        if (sqliteDirectory == null || sqliteDirectory.trim().isEmpty()) {
            sqliteDirectory = DEFAULT_SIM_SQLITE_DIRECTORY;
        }

        simulationRepositoryConfig =
                new ThingStoreProviderConfig(repositoryMode, Path.of(sqliteDirectory));
    }

    public ThingStoreProviderConfig getSimulationRepositoryConfig() {
        return simulationRepositoryConfig;
    }

    public void setShoppingCartBugModeFromArgs(final String[] args) {
        shoppingCartBugMode = ShoppingCartBugMode.fromArgs(args);
    }

    public ShoppingCartBugMode getShoppingCartBugMode() {
        return shoppingCartBugMode;
    }

    public Duration getSessionCleanupInterval() {
        return sessionCleanupInterval(System.getenv());
    }

    static Duration sessionCleanupInterval(final Map<String, String> environment) {
        String configured = environment.get(SESSION_CLEANUP_INTERVAL_ENV);
        if (configured == null) {
            return DEFAULT_SESSION_CLEANUP_INTERVAL;
        }

        try {
            Duration interval = Duration.ofMinutes(Long.parseLong(configured.trim()));
            if (interval.toMillis() > 0) {
                return interval;
            }
        } catch (IllegalArgumentException | ArithmeticException e) {
            // Invalid or overflowing intervals use the same default as an absent override.
        }
        LoggerFactory.getLogger(ChallengerConfig.class)
                .warn(
                        "Invalid {} value '{}'; using 10 minutes",
                        SESSION_CLEANUP_INTERVAL_ENV,
                        configured);
        return DEFAULT_SESSION_CLEANUP_INTERVAL;
    }

    public void setToMultiPlayerMode() {
        single_player_mode = false;
    }

    public void setToCloudPersistenceMode() {
        persistenceLayer = new PersistenceLayer(PersistenceLayer.StorageType.CLOUD);
    }

    public void setGuiToKeepSessionAlive() {
        guiStayAlive = true;
    }

    public void setToNoPersistenceMode() {
        persistenceLayer = new PersistenceLayer(PersistenceLayer.StorageType.NONE);
    }

    public void enableAdminApi() {
        isAdminApiEnabled = true;
    }

    private static String argValue(final String[] args, final String argName) {
        if (args == null) {
            return null;
        }

        for (String arg : args) {
            if (arg == null) {
                continue;
            }
            if (arg.equalsIgnoreCase(argName)) {
                return "";
            }
            if (arg.toLowerCase().startsWith(argName.toLowerCase() + "=")) {
                return arg.substring(arg.indexOf("=") + 1).trim();
            }
        }
        return null;
    }

    private static boolean hasArg(final String[] args, final String argName) {
        if (args == null) {
            return false;
        }

        for (String arg : args) {
            if (arg != null && arg.equalsIgnoreCase(argName)) {
                return true;
            }
        }
        return false;
    }
}
