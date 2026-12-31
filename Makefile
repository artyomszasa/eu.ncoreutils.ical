# Release helpers. ~/.gradle/gradle.properties holds the Central token (mavenCentralUsername/Password). The signing key
# is read from $(SIGNING_KEY) (ASCII-armored, still protected by the passphrase), and the GPG passphrase is asked for
# on every signed run. Both are passed only to that one Gradle process, as environment variables: they appear neither
# on the command line (process list) nor in the shell history. (The signing.password property cannot be passed this
# way: Gradle ignores ORG_GRADLE_PROJECT_ variables whose name contains a dot.)
#
# Create the key file once:  gpg --export-secret-keys --armor 2499DB0C > ~/.gnupg/ical-signing.asc && chmod 600 ~/.gnupg/ical-signing.asc

SHELL := /bin/bash
VERSION := $(shell sed -n 's/^version = "\(.*\)"/\1/p' build.gradle.kts)
SIGNING_KEY ?= $(HOME)/.gnupg/ical-signing.asc
SIGNING_KEY_ID ?= 2499DB0C

# JDK 24+ warns when Gradle's launcher loads its native library; this flag allows it and silences the warning.
export GRADLE_OPTS := --enable-native-access=ALL-UNNAMED $(GRADLE_OPTS)

# Asks for the passphrase without echoing it, then runs Gradle with the in-memory signing key. --no-daemon: no
# daemon keeps the key and the passphrase in memory after the build.
define with_passphrase
	@test -r "$(SIGNING_KEY)" || { echo "Missing signing key $(SIGNING_KEY) (see the top of the Makefile)"; exit 1; }
	@read -rsp "GPG passphrase: " P && echo && \
	env "ORG_GRADLE_PROJECT_signingInMemoryKey=$$(cat "$(SIGNING_KEY)")" \
		"ORG_GRADLE_PROJECT_signingInMemoryKeyId=$(SIGNING_KEY_ID)" \
		"ORG_GRADLE_PROJECT_signingInMemoryKeyPassword=$$P" \
		./gradlew --no-daemon --quiet $(1)
endef

.PHONY: publish publish-release publish-local test

## Builds, tests and uploads $(VERSION) to the Central Portal. Release it with "Publish" on central.sonatype.com.
publish: check-clean
	$(call with_passphrase,clean build publishToMavenCentral)
	@echo "Uploaded $(VERSION). Release it at https://central.sonatype.com/publishing/deployments"

## Same as publish, but releases right away (published versions can never be changed or deleted).
publish-release: check-clean
	$(call with_passphrase,clean build publishAndReleaseToMavenCentral)

## Signed publish to ~/.m2 only: checks the key, the passphrase and the setup without uploading anything.
publish-local:
	$(call with_passphrase,publishToMavenLocal)
	@ls ~/.m2/repository/eu/ncoreutils/ical/$(VERSION)/*.asc

test:
	./gradlew test

.PHONY: check-clean
check-clean:
	@if [ -n "$$(git status --porcelain)" ]; then \
		echo "Uncommitted changes: commit them first, so the published $(VERSION) matches a commit."; exit 1; fi
	@echo "Publishing eu.ncoreutils:ical:$(VERSION)"
