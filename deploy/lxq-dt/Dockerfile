ARG LXQ_JRE_IMAGE=eclipse-temurin:17-jre-noble
FROM ${LXQ_JRE_IMAGE}

RUN apt-get update \
    && apt-get install -y --no-install-recommends curl ffmpeg fontconfig fonts-dejavu-core fonts-noto-cjk fonts-wqy-zenhei \
    && ffmpeg -hide_banner -encoders 2>/dev/null | grep -q ' libx264 ' \
    && ffmpeg -hide_banner -encoders 2>/dev/null | grep -q ' libwebp ' \
    && rm -rf /var/lib/apt/lists/*

WORKDIR /opt/lxq-dt
COPY monomer.jar ./monomer.jar

EXPOSE 9299
ENTRYPOINT ["java", "-Xms128m", "-Xmx1024m", "-Dfile.encoding=UTF-8", "-Duser.timezone=GMT+08", "-jar", "/opt/lxq-dt/monomer.jar"]
