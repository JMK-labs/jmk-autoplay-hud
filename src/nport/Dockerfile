# Build image of nport: the official Rust image, pinned by digest, plus the ARMv7 musl target and clippy.
# Nothing is installed on the Mac.
FROM rust:1.85.0-slim-bookworm@sha256:1829c432be4a592f3021501334d3fcca24f238432b13306a4e62669dec538e52
RUN rustup target add armv7-unknown-linux-musleabi && rustup component add clippy
