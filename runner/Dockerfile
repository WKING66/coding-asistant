FROM python:3.13-alpine

RUN apk add --no-cache docker-cli

WORKDIR /app
COPY runner.py /app/runner.py

EXPOSE 9130
CMD ["python", "/app/runner.py"]
