# 사이트보드

`master`에서 Android 앱과 [웹앱](https://leean0121.github.io/siteboard/)을 함께 관리합니다.

## 화면 개발과 배포

1. 저장소 루트에서 `npm ci`를 실행합니다.
2. `src/index.tsx`에서 공통 화면을, `src/forms.tsx`에서 Android 입력 화면을 수정합니다. 브라우저의 사진 보관과 작성 화면은 `src/browserRecords.tsx`에 있습니다.
3. 화면을 배포할 때는 `build.tsx`의 `siteboard-release` 번호를 올립니다. 이미 설치된 앱은 버전과 호환 메타데이터가 맞는 문서만 수신합니다.
4. `npm run check && npm run build`로 검증합니다. `python3 -m http.server 8080 --directory web`으로 실행한 뒤 브라우저에서 `http://localhost:8080/`을 엽니다.
5. 소스와 생성한 `web/index.html`, `web/forms.html`, `web/browser.js`, `web/sw.js`를 함께 커밋합니다. `master`에 푸시하면 GitHub Actions가 다시 빌드해 파일 일치를 확인하고 `web/`만 Pages에 배포합니다.

## 저장 위치

- 브라우저의 ‘내 기기’ 기록과 사진은 해당 브라우저의 IndexedDB에 저장됩니다. 사이트 데이터 삭제 시 함께 사라지므로 원본은 별도로 보관하세요. CSV에는 사진이 포함되지 않습니다.
- 내 기록 열기에서 불러온 CSV와 Google Drive 백업은 조회용입니다. 웹 작성 기록이 Android 또는 Drive로 자동 전송되지 않습니다.
- 처음 온라인으로 접속해 서비스 워커가 설치된 후 정적 화면과 내 기기 기록을 오프라인에서도 사용할 수 있습니다. 새 버전이 대기 중이면 열려 있는 사이트보드 탭을 모두 닫고 다시 엽니다.
- Android 앱은 기존 Room 데이터와 기기 기능을 사용합니다. 웹 화면과 Android 기능의 연결은 `WebWorkspace.kt`와 `WebFormPage.kt`에서 처리합니다.

## Android

Gradle의 `syncWebScreens` 작업이 `web/`의 두 HTML 파일을 앱 내장 화면으로 복사합니다. 각 파일은 512 KiB 이하여야 합니다. 기존 설치본이 지원하지 않는 기기 기능 변경은 Android 배포가 필요합니다. 구버전에서는 기존 경로를 유지하도록 `webFeatures` 값을 확인하세요.

서명 파일과 계정 인증 자료는 저장소 외부에서 관리합니다.
