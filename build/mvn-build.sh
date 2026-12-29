#!/usr/bin/env bash
echo 'taier Building...'

mvn clean package -DskipTests -T 1C -pl \
taier-ui,\
taier-data-develop,\
taier-common,\
taier-worker/taier-worker-plugin,\
taier-datasource/taier-datasource-plugin,\
taier-elector/taier-elector-plugins/taier-elector-mysql,\
taier-elector/taier-elector-plugins/taier-elector-zookeeper \
-am -amd
