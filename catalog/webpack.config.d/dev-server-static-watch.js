// Serves the repository root (for source maps) without watching it. Watching opens one file
// watcher per directory, which exceeds the per-process open file limit on macOS (EMFILE).
;(function (config) {
  const devServer = config.devServer;
  if (!devServer || !devServer.static) return;
  const entries = Array.isArray(devServer.static) ? devServer.static : [devServer.static];
  devServer.static = entries.map((entry) =>
    typeof entry === "string" ? { directory: entry, watch: false } : entry,
  );
})(config);
