# One Dockerfile for every Java service (build arg SERVICE = identity, ticket or conversation), built from the jar
# Gradle already made: ./gradlew bootJar && podman compose --profile app build
# (no JDK or Gradle inside the image, so it stays a ~300 MB JRE image and builds in seconds).
# --platform=$BUILDPLATFORM: the extracted classes are the same on every CPU, so this stage runs natively even when
# building the VM's arm64 image on an x86 laptop (only the final stage is the target CPU's).
FROM --platform=$BUILDPLATFORM docker.io/eclipse-temurin:25-jre AS extract
ARG SERVICE
COPY apps/${SERVICE}/build/libs/${SERVICE}.jar /tmp/app.jar
# Unpacked: starts faster than a fat jar, and class data sharing needs classes at a stable path.
# Separate stage, so the fat jar never becomes a layer of the final image.
RUN java -Djarmode=tools -jar /tmp/app.jar extract --destination /app

FROM docker.io/eclipse-temurin:25-jre
RUN useradd --system --uid 10001 app && mkdir /cds && chown app /cds
COPY --from=extract /app /app
WORKDIR /app
USER app
# Dynamic class data sharing: the first run writes the class metadata it loaded to /cds/app.jsa on a clean exit
# ("compose stop"); later starts of the same container map that file read-only. No volume on purpose: an archive
# only fits the image it was made from, and a rebuilt image gets a new container, so it is remade automatically. Faster start, and JVMs started from the same archive share those
# pages instead of each holding its own copy. Memory flags come from JAVA_TOOL_OPTIONS (compose.yaml).
ENTRYPOINT ["java", "-XX:+AutoCreateSharedArchive", "-XX:SharedArchiveFile=/cds/app.jsa", "-Xlog:cds=error", "-jar", "/app/app.jar"]
