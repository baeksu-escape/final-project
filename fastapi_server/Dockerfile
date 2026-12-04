# FP-142·FP-286 예측 서버(FastAPI) 컨테이너. 전체 실행은 저장소 맨 위 docker-compose.yml(README 「Docker로 켜기」),
# Docker 없이 켜는 가상환경 방법(이 폴더 README 「실행」)도 그대로 쓸 수 있다.
# 모델 파일(artifacts/)은 이미지에 넣지 않고 실행할 때 볼륨으로 연결한다 — 모델을 바꿀 때 파일만 바꾸고 다시 켜면 된다.
FROM python:3.11-slim

# LightGBM이 실행할 때 쓰는 시스템 라이브러리 (slim 이미지에는 없다)
RUN apt-get update \
    && apt-get install -y --no-install-recommends libgomp1 \
    && rm -rf /var/lib/apt/lists/*

WORKDIR /app

# 라이브러리 먼저 설치 — requirements.txt가 그대로면 다시 만들 때 이 단계를 건너뛰어 빠르다
COPY requirements.txt .
RUN pip install --no-cache-dir -r requirements.txt

# 서버 코드만 넣는다(학습 데이터·생성 코드·테스트는 .dockerignore로 뺀다)
COPY main.py .
COPY routers/ routers/
COPY schemas/ schemas/
COPY pipeline/ pipeline/
COPY training/ training/
# 모델 파일 자리 — docker-compose.yml이 fastapi_server/artifacts를 여기에 읽기 전용으로 연결한다
RUN mkdir -p artifacts

EXPOSE 8000
# 0.0.0.0 = 컨테이너 밖(-p로 연결한 내 PC 포트)에서 들어오는 요청을 받는다
CMD ["uvicorn", "main:app", "--host", "0.0.0.0", "--port", "8000"]
