# ComicStream

FTP / FTPS / SFTP 원격 서버에 연결하여 압축파일(`.zip`, `.cbz`)을 기기에 다운로드하거나 압축을 풀지 않고 **즉시 스트리밍으로 열람**할 수 있는 안드로이드 만화책 뷰어 앱입니다.

## 주요 기능

- **Zero-Download 스트리밍**: `SeekableByteChannel` + `Apache Commons Compress`를 통해 원격 ZIP/CBZ 파일의 Central Directory만 먼저 파싱하고, 열람하는 페이지의 바이트 구간만 실시간으로 읽어옵니다.
- **SFTP / FTP / FTPS 지원**: `JSch` 기반 SFTP 및 `Apache Commons Net` 기반 FTP/FTPS(`REST` 오프셋 탐색 + Read-Ahead 블록 캐시) 지원.
- **리스트 썸네일 & 영구 보존**: 원격 디렉터리 탐색 시 압축파일의 첫 페이지 오프셋만 읽어 저용량 WebP 썸네일을 생성하며, 설정에서 사용자가 직접 삭제하기 전까지 영구 보존됩니다.
- **몰입형 만화 뷰어**: 좌→우, 우→좌(일본만화), 웹툰(세로 스크롤) 모드 및 핀치 줌, 슬라이딩 윈도우 백그라운드 프리페칭, `UTF-8`/`CP949` 인코딩 즉시 전환 지원.
- **보안 저장**: Android Keystore(`AES/GCM/NoPadding`)를 사용한 서버 비밀번호 암호화 저장.

## 빌드 방법

```bash
gradle testDebugUnitTest assembleDebug
```

생성된 APK 경로: `app/build/outputs/apk/debug/app-debug.apk`
