# 与 Windows 演示一致的 MinIO 社区服务器版本，由 conda-forge 分发。
FROM mambaorg/micromamba:2.3.3
RUN micromamba install --yes --name base --channel conda-forge minio-server=2025.10.15.17.29.55 \
    && micromamba clean --all --yes
USER root
RUN mkdir -p /data && chown "$MAMBA_USER" /data
USER $MAMBA_USER
ENTRYPOINT ["/opt/conda/bin/minio"]
