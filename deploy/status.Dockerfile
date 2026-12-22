FROM python:3.13-alpine@sha256:2dafa4c95926379dcc636436837cce19e084c7c42cf65f141e011529febca06e
RUN mkdir /out && chown 10001:10001 /out
COPY deploy/status_snapshot.py /app/status_snapshot.py
USER 10001:10001
ENTRYPOINT ["python", "-B", "/app/status_snapshot.py"]
