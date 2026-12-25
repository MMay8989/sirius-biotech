FROM python:3.12-slim
ENV PYTHONDONTWRITEBYTECODE=1 PYTHONUNBUFFERED=1 SBS_DEMO_MAIL=0 SBS_ENV=production
WORKDIR /srv
COPY requirements.txt .
RUN pip install --no-cache-dir -r requirements.txt \
    && groupadd -r -g 10001 sbs \
    && useradd -r -u 10001 -g sbs -d /srv -s /usr/sbin/nologin sbs \
    && mkdir -p /data/uploads /data/chat-images /data/chat-files \
    && chown -R sbs:sbs /data /srv \
    && chmod 0750 /data /data/uploads /data/chat-images /data/chat-files
COPY --chown=sbs:sbs *.py ./
COPY --chown=sbs:sbs mail ./mail
COPY --chown=sbs:sbs static ./static
COPY --chown=sbs:sbs fixtures ./fixtures
USER 10001:10001
EXPOSE 8080
HEALTHCHECK --interval=30s --timeout=5s --start-period=10s --retries=3 \
    CMD ["python", "-c", "import urllib.request; urllib.request.urlopen('http://127.0.0.1:8080/health', timeout=3)"]
CMD ["uvicorn", "main:app", "--host", "0.0.0.0", "--port", "8080", "--workers", "1", "--no-proxy-headers", "--no-access-log"]
