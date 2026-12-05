FROM eclipse-temurin:17-jdk AS build

WORKDIR /build
COPY backend/src/*.java ./src/
COPY backend/lib/mysql-connector-j-26.7.0.jar ./lib/
RUN mkdir -p classes \
    && javac -encoding UTF-8 \
        -cp lib/mysql-connector-j-26.7.0.jar \
        -d classes src/*.java

FROM eclipse-temurin:17-jre

WORKDIR /app
RUN useradd --system --uid 10001 --create-home app
COPY --from=build --chown=app:app /build/classes ./backend/classes
COPY --from=build --chown=app:app /build/lib/mysql-connector-j-26.7.0.jar ./backend/lib/
COPY --chown=app:app index.html auth.html dashboard.html matches.html my-reports.html notifications.html report-found.html report-lost.html ./
COPY --chown=app:app css/ ./css/
COPY --chown=app:app js/ ./js/

ENV SMARTFIND_WEB_ROOT=/app
EXPOSE 8080
USER app
CMD ["java", "-cp", "backend/classes:backend/lib/mysql-connector-j-26.7.0.jar", "ApiServer"]
