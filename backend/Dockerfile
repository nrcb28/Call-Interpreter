FROM python:3.12-slim
WORKDIR /app
COPY requirements.txt .
RUN pip install --no-cache-dir -r requirements.txt && useradd --uid 10001 --create-home appuser
COPY relay.py rtc_signaling.py .
USER appuser
EXPOSE 8000
CMD ["uvicorn", "relay:app", "--host", "0.0.0.0", "--port", "8000", "--no-access-log", "--ws-max-size", "32768", "--ws-max-queue", "16", "--ws-per-message-deflate", "false"]
