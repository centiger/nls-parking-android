# NLS Android v1.0 시험판
새 GitHub 저장소에 이 프로젝트의 내용 전체를 올립니다. 기존 PWA 저장소는 유지합니다. `.github/workflows/build.yml`도 반드시 포함합니다. Actions > Build Android APK > 실행 결과 > Artifacts에서 ZIP을 내려받아 app-debug.apk를 설치합니다. 공용 비밀번호는 기존과 동일하며 소스에 저장하지 않습니다.

기존 PWA와 동일한 parking 및 radio24 경로를 사용합니다. 송신은 기존 웹 녹음, 수신은 Android foreground service 및 MediaPlayer로 처리합니다. 5초가 지난 음성은 재생하지 않습니다. 알림 또는 앱에서 무전을 종료합니다. 화면 유지 버튼을 끄고 화면 잠금 테스트를 하십시오. 강제 종료, 절전, 네트워크 단절, 오디오 포맷 및 다른 앱 오디오와의 충돌은 실제 기기 검증이 필요합니다. 드래그 선택은 이번 시험판에 미포함입니다. Debug APK는 시험용이며 재빌드 시 서명 변경으로 기존 앱 삭제가 필요할 수 있습니다.
