#!/usr/bin/env bash
set -e
echo 'taier Building...'

mvn clean package -DskipTests -T 1C -pl \
taier-ui,\
taier-data-develop,\
taier-elector/taier-elector-plugins/taier-elector-mysql,\
taier-elector/taier-elector-plugins/taier-elector-zookeeper \
-am
