# Servicos falsos da homologacao (spec 18e): so o falsos.py, sem pip, sem rede.
FROM python:3.13-slim
WORKDIR /falsos
COPY falsos.py ./
ENV PYTHONUNBUFFERED=1
CMD ["python", "/falsos/falsos.py", "evolution"]
