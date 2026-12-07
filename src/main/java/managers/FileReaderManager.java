package managers;
import dataProviders.ConfigFileReader;
/** Thread-safe lazy singleton for immutable application configuration. */
public final class FileReaderManager {
 private static final class Holder { private static final FileReaderManager INSTANCE = new FileReaderManager(); }
 private final ConfigFileReader config = new ConfigFileReader();
 private FileReaderManager() {}
 public static FileReaderManager getInstance() { return Holder.INSTANCE; }
 public ConfigFileReader getConfigReader() { return config; }
}
