{{- define "gateflow.fullname" -}}
{{- printf "%s-gateflow" .Release.Name | trunc 45 | trimSuffix "-" -}}
{{- end -}}

{{- define "gateflow.labels" -}}
app.kubernetes.io/name: gateflow
app.kubernetes.io/instance: {{ .Release.Name | quote }}
{{- end -}}

{{- define "gateflow.secureContainer" -}}
allowPrivilegeEscalation: false
readOnlyRootFilesystem: true
capabilities:
  drop: [ALL]
{{- end -}}

{{- define "gateflow.redisAddress" -}}
{{- if .Values.redis.bundled -}}
{{- printf "%s-redis" (include "gateflow.fullname" .) -}}
{{- else -}}
{{- required "redis.address is required when bundled Redis is disabled" .Values.redis.address -}}
{{- end -}}
{{- end -}}

{{- define "gateflow.upstream" -}}
{{- $root := index . 0 -}}
{{- $backend := index . 1 -}}
{{- if $root.Values.upstreams.bundled -}}
{{- printf "http://%s-upstream-%s:8000" (include "gateflow.fullname" $root) $backend -}}
{{- else -}}
{{- required (printf "upstreams.%s is required when bundled upstreams are disabled" $backend) (index $root.Values.upstreams $backend) -}}
{{- end -}}
{{- end -}}
