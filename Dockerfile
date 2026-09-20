FROM golang:1.24-alpine AS build
WORKDIR /workspace
COPY go.mod go.sum ./
RUN --mount=type=cache,target=/go/pkg/mod go mod download
COPY cmd ./cmd
COPY internal ./internal
RUN --mount=type=cache,target=/root/.cache/go-build \
    CGO_ENABLED=0 go build -trimpath -ldflags="-s -w" -o /tinywallet-server ./cmd/server

FROM alpine:3.22
RUN apk add --no-cache ca-certificates \
    && addgroup -S tinywallet \
    && adduser -S -G tinywallet tinywallet
COPY --from=build /tinywallet-server /usr/local/bin/tinywallet-server
EXPOSE 8080
USER tinywallet:tinywallet
ENTRYPOINT ["/usr/local/bin/tinywallet-server"]
