# Reproducible Android build environment for CamCam.
# Base image ships JDK 17 + SDKMAN; we add the Android command-line SDK + Gradle.
FROM mcr.microsoft.com/devcontainers/java:1-17-bookworm

ENV ANDROID_HOME=/opt/android-sdk
ENV ANDROID_SDK_ROOT=${ANDROID_HOME}
ENV PATH=${PATH}:${ANDROID_HOME}/cmdline-tools/latest/bin:${ANDROID_HOME}/platform-tools

ARG CMDLINE_TOOLS_VERSION=11076708
ARG ANDROID_PLATFORM=35
ARG BUILD_TOOLS=35.0.0
ARG GRADLE_VERSION=8.11.1

USER root
# The base image ships a Yarn apt repo whose GPG key has expired, which breaks
# `apt-get update`. Drop any apt source referencing it before updating.
RUN find /etc/apt/sources.list.d/ -type f -exec grep -q 'dl.yarnpkg.com' {} \; -delete \
 && apt-get update \
 && apt-get install -y --no-install-recommends unzip wget \
 && rm -rf /var/lib/apt/lists/*

# Android command-line tools
RUN mkdir -p ${ANDROID_HOME}/cmdline-tools \
 && wget -q "https://dl.google.com/android/repository/commandlinetools-linux-${CMDLINE_TOOLS_VERSION}_latest.zip" -O /tmp/cmdline.zip \
 && unzip -q /tmp/cmdline.zip -d ${ANDROID_HOME}/cmdline-tools \
 && mv ${ANDROID_HOME}/cmdline-tools/cmdline-tools ${ANDROID_HOME}/cmdline-tools/latest \
 && rm /tmp/cmdline.zip

# Accept licenses + install the SDK pieces the project needs
RUN yes | sdkmanager --licenses > /dev/null \
 && sdkmanager "platform-tools" "platforms;android-${ANDROID_PLATFORM}" "build-tools;${BUILD_TOOLS}"

# Gradle (used once to materialize the project wrapper, and as a fallback)
RUN wget -q "https://services.gradle.org/distributions/gradle-${GRADLE_VERSION}-bin.zip" -O /tmp/gradle.zip \
 && unzip -q /tmp/gradle.zip -d /opt \
 && ln -s /opt/gradle-${GRADLE_VERSION}/bin/gradle /usr/local/bin/gradle \
 && rm /tmp/gradle.zip

RUN chown -R vscode:vscode ${ANDROID_HOME}

# Pre-create the Gradle and Claude Code homes with vscode ownership. The devcontainer
# mounts named volumes here for persistence; a fresh volume inherits this dir's
# ownership, so the vscode user can write to them (otherwise the volume is root-owned
# and Gradle fails to extract its native libs / Claude Code can't store credentials).
RUN mkdir -p /home/vscode/.gradle /home/vscode/.claude \
 && chown -R vscode:vscode /home/vscode/.gradle /home/vscode/.claude

USER vscode
