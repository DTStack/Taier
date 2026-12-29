# taier-elector

This module keeps the original elector project layout: `taier-elector-common`,
`taier-elector-client`, `taier-elector-plugins` (core, RDBMS, MySQL and
ZooKeeper), and `taier-elector-test`. The scheduler depends on the client JAR;
the MySQL and ZooKeeper implementations are loaded from separate plugin JARs.

Build both plugins from the repository root:

```bash
mvn -pl taier-elector/taier-elector-plugins/taier-elector-mysql,taier-elector/taier-elector-plugins/taier-elector-zookeeper -am -DskipTests package
```

Each plugin is shaded and copied to
`taier-elector/taier-elector-plugins/pluginLibs/<plugin>/` and
`electorPlugins/pluginLibs/<plugin>/`. The latter matches the default
`elector.pluginLibs.path` used when running from the repository root. Set that
property when deploying the application from another directory. The copied JAR
name includes the current branch's final path component.

The test submodules retain the source project's integration tests. They need
the corresponding MySQL or ZooKeeper service to run.
Set `TAIER_TEST_MYSQL_PASSWORD` for MySQL tests (default is empty).
Client tests resolve the plugin directory relative to the client test module.
Use `-Delector.pluginLibs.path=/absolute/path/to/pluginLibs` to override it.
