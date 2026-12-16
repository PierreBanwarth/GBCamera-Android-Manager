# GBCamera Telemetry Collector — runtime image
FROM python:3.12-slim

WORKDIR /collector

COPY requirements.txt .
RUN pip install --no-cache-dir fastapi uvicorn[standard]

COPY app ./app

# Render/Fly inject the listen port via PORT; default to 8000 elsewhere.
ENV PORT=8000
EXPOSE 8000

CMD uvicorn app.main:create_app --factory --host 0.0.0.0 --port ${PORT}
