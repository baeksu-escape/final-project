# E2E 연동 점검 (FP-143)

화면(React) → Spring(8080) → FastAPI(8000) → DB 저장까지 한 흐름이 동작하는지 확인한다. 자동 점검은 [e2e_check.py](e2e_check.py)가 하고, 기대 결과 표와 수동 점검은 [README_DETAIL.md](README_DETAIL.md)에 있다.

## 준비

- DB는 평소 **로컬 DB**를 쓴다. 점수 산출(E2E-03)이 평가 1행을 저장하므로 공용 DB는 통합 테스트 때만 쓴다.
- 백엔드(8080)와 FastAPI(`uvicorn main:app --port 8000`)를 켠다. 화면은 자동 점검에 필요 없다.
- 시연 계정 비밀번호는 저장소 밖 env 파일의 `AVENUE_DEMO_PASSWORD`에서 읽는다.

## 자동 점검 (저장소 루트에서)

```powershell
python -I -X utf8 docs/spec/e2e/e2e_check.py --env-file "$env:USERPROFILE\avenue-secrets\avenue_dev.env"
python -I -X utf8 docs/spec/e2e/e2e_check.py --login demo_self --env-file "$env:USERPROFILE\avenue-secrets\avenue_dev.env"
```

파이썬 기본 라이브러리만 쓴다. 항목마다 `PASS/FAIL/SKIP`과 근거 한 줄을 출력하고, FAIL이 있으면 종료 코드 1이다.

## 결과 기록

점검할 때마다 날짜·DB(로컬/공용)·계정·PASS/FAIL 수를 `docs/logs/`에 남긴다. 수동 점검(M-01~M-06)은 DETAIL 참고.
