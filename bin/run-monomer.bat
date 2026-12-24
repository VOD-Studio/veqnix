@echo off
chcp 65001 >nul
echo.
echo [信息] 启动云门户单体应用 monomer（HTTP 9299）
echo [信息] 默认 dev 环境：MySQL 3307（monomer-lxq-cloud）、Redis 6379（可通过 SPRING_PROFILES_ACTIVE 切换）
echo.

%~d0
cd %~dp0

cd ..
java -Dfile.encoding=UTF-8 -jar lxq-monomer\target\monomer.jar

pause
