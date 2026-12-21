# Build stage: a static binary (no C library needed), modules downloaded in their own cached layer.
# Runs on the builder's own CPU and cross-compiles for the target's (GOARCH): no emulation for the arm64 image.
FROM --platform=$BUILDPLATFORM docker.io/library/golang:1.27-alpine AS build
ARG TARGETARCH
WORKDIR /src
COPY go.mod go.sum ./
RUN go mod download
COPY *.go ./
RUN CGO_ENABLED=0 GOARCH=$TARGETARCH go build -trimpath -ldflags="-s -w" -o /integration .

# Run stage: just the binary on distroless (no shell, no package manager), as a non-root user.
FROM gcr.io/distroless/static-debian12:nonroot
COPY --from=build /integration /integration
EXPOSE 2525 8084
ENTRYPOINT ["/integration"]
