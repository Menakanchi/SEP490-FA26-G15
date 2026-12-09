# Backend VehicSim: Spring Boot (Java 21). Bộ mô phỏng động học chạy trong tiến trình Java (lõi com.vsos.core, ADR-042);
# MOBO chạy qua cầu nối tiến trình nền Python BoTorch (mobo/, ADR-087);
# worker/ chỉ là adapter CARLA, chạy trên máy có CARLA chứ không trong image này.

# ---- Stage 1: Build ----
FROM eclipse-temurin:21-jdk AS build
WORKDIR /build
COPY .mvn .mvn
COPY mvnw pom.xml ./
# mvnw có thể mang CRLF khi build từ working tree Windows: bỏ \r trước khi chạy.
RUN sed -i 's/\r$//' mvnw && chmod +x mvnw && ./mvnw -B -q dependency:go-offline
COPY src src
RUN ./mvnw -B -q -DskipTests package

# ---- Stage 2: Runtime ----
# Ghim Ubuntu 24.04 (noble): python3 là 3.12, bản MOBO đã thử (ADR-087). Thẻ 21-jre không ghim đã chuyển sang Ubuntu có Python 3.14,
# nơi numpy<2 / scipy<1.16 không có wheel dựng sẵn nên pip phải biên dịch và hỏng vì image không có trình biên dịch.
FROM eclipse-temurin:21-jre-noble
RUN apt-get update \
    && apt-get install -y --no-install-recommends curl python3 python3-venv \
    && rm -rf /var/lib/apt/lists/* \
    && useradd -m appuser
WORKDIR /app

# Cài PyTorch bản CPU + BoTorch vào /app/mobo/.venv trước khi copy app.jar để giữ cache layer.
COPY mobo/requirements.txt /app/mobo/requirements.txt
RUN python3 -m venv /app/mobo/.venv \
    && /app/mobo/.venv/bin/pip install --no-cache-dir --index-url https://download.pytorch.org/whl/cpu "torch>=2.2.2,<3.0" \
    && /app/mobo/.venv/bin/pip install --no-cache-dir -r /app/mobo/requirements.txt \
    && /app/mobo/.venv/bin/python -c "import torch, botorch, gpytorch"
COPY mobo/__init__.py mobo/engine.py mobo/bridge.py /app/mobo/

COPY --from=build /build/target/vehicsim-backend-1.0.0.jar app.jar
# Chỉ data/ cần quyền ghi cho appuser. `chown -R /app` sẽ sao chép lại cả mobo/.venv (~1,4 GB) thành một lớp mới.
RUN mkdir -p data/vehicsim && chown -R appuser:appuser /app/data
USER appuser

ENV VEHICSIM_MOBO_PYTHON=/app/mobo/.venv/bin/python \
    VEHICSIM_MOBO_SCRIPT=/app/mobo/bridge.py

EXPOSE 8001

HEALTHCHECK --interval=30s --timeout=10s --start-period=40s --retries=3 \
    CMD curl -fsS http://localhost:8001/health || exit 1

ENTRYPOINT ["java", "-jar", "app.jar"]
