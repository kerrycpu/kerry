@echo off
java -jar %~dp0target\demo-0.0.1-SNAPSHOT.jar --spring.profiles.active=local %*
