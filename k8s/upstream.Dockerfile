FROM python:3.13-alpine@sha256:2dafa4c95926379dcc636436837cce19e084c7c42cf65f141e011529febca06e
COPY demo/upstreams/server.py /demo/server.py
USER 10001:10001
EXPOSE 8000
ENTRYPOINT ["python", "-B", "/demo/server.py"]
