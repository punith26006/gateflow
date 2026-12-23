FROM python:3.13-alpine@sha256:2dafa4c95926379dcc636436837cce19e084c7c42cf65f141e011529febca06e
# Both processes use only the standard library.
RUN apk upgrade --no-cache \
    && python -m pip uninstall --yes pip \
    && rm -r /usr/local/lib/python3.13/ensurepip \
    && mkdir /out && chown 10001:10001 /out
COPY deploy/status_snapshot.py /app/status_snapshot.py
COPY demo/upstreams/server.py /app/upstream.py
USER 10001:10001
ENTRYPOINT ["python", "-B"]
CMD ["/app/status_snapshot.py"]
