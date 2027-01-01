#!/bin/sh
# Builds Neurolings.jar and target/lib using JDK 25 and Maven.
set -e
cd "$(dirname "$0")"
rm -rf target/combined-src
mvn -q clean package
cp target/Neurolings.jar Neurolings.jar
echo "Done: Neurolings.jar (dependencies in target/lib)"
