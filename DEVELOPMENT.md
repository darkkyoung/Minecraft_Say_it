# Say It! 개발 및 검증

## 빌드

개발 기준은 `gradle.properties`와 `build.gradle`입니다. JDK 25, Gradle 9.8.0, Python 3.11 이상 및 .NET 10 SDK를 사용합니다.

```sh
python3 -m unittest discover -s scripts
gradle build
gradle downloadAssets
gradle runClientGameTest
python3 scripts/package.py
python3 scripts/native.py
dotnet run --project launcher/Tests -c Release -- release
dotnet publish launcher/App -c Release -o publish
```

Fabric GameTest는 격리된 테스트 월드를 생성하며 테스트 서버용 EULA 설정을 사용합니다. 그래픽 장치가 없는 Linux 호스트는 [워크플로](.github/workflows/release.yml)의 Mesa·Xvfb 설정을 참고하세요. `release/validation-cache`는 테스트에만 필요한 비공개 작업 폴더입니다. 공개 배포에는 설치 EXE, Say It! JAR, Fabric 프로필, manifest.json과 SHA-256 목록만 사용합니다.

## 코드 구조

| 처리 단계 | 구현 |
| --- | --- |
| 사용자 입력 | SayItClient가 텍스트 명령과 V 키를 등록하고 순정 리소스의 한국어 이름을 레지스트리 ID에 연결합니다. |
| 로컬 인식 | Microphone이 세션마다 하나의 작업 스레드를 사용합니다. ModelFiles가 고정 SHA-256을 확인하고 모델을 풉니다. KoreanSpeech가 Vosk 어휘를 조회해 복합어를 분할합니다. |
| 요청 | Names가 완결된 발화를 확인합니다. Request에는 최대 128자의 블록 ID만 들어갑니다. |
| 권한과 범위 | SayIt이 접속자와 권한을 확인합니다. 한 명당 한 작업, 서버당 최대 8작업입니다. 5틱 이내 중복 요청을 버립니다. |
| 삭제 | Cube는 음수 좌표와 높이 제한을 처리합니다. Sweep은 각 섹션의 팔레트로 불필요한 검사를 건너뜁니다. 한 번에 최대 16,384곳을 읽고 2,048곳을 씁니다. 서버 틱 전체의 목표 예산은 약 4ms입니다. 주변 갱신으로 이를 넘길 수 있습니다. |
| 설치 | launcher/Core는 버전별 manifest와 다운로드 해시를 확인합니다. 파일을 준비한 후 백업과 복구 기록을 남기고 마지막에 설치 상태를 갱신합니다. |

삭제된 블록을 되돌리는 기능은 없습니다. 설치기 복구 기록은 설치 파일과 런처 프로필에만 적용합니다. 다른 월드로 이동하거나 접속을 끝내는 등 작업이 취소되어도 이미 적용한 블록 변경은 남습니다.

## Minecraft 버전 업데이트

- 기본 브랜치에 코드가 올라오면 고정된 게임 버전을 빌드합니다. 예약 작업은 Mojang 버전 목록의 최신 정식 버전을 조회합니다. 이미 해당 게임 버전의 배포가 있으면 예약 실행을 생략합니다.
- 새 버전의 Java 요구 사항과 Fabric Loader 및 정확한 버전용 Fabric API를 확인합니다. 일회성 체크아웃에서만 Gradle 속성을 갱신합니다. 런처에는 버전 목록을 하드코딩하지 않습니다.
- [Actions](https://github.com/darkkyoung/Minecraft_Say_it/actions/workflows/release.yml)의 Run workflow에서 정식 버전을 지정하면 해당 버전을 다시 빌드할 수 있습니다. 수동 배포도 main에서 검사에 성공해야 합니다. 이미 지원하는 다른 게임 버전에 수정 사항을 반영할 때 이 기능을 씁니다.
- 브랜치 쓰기나 임의 태그 덮어쓰기 없이 커밋별 프리릴리스를 만듭니다. 배포 태그는 `dev-mc<게임 버전>-<빌드 번호>-<커밋 앞 12자>`입니다. 배포 권한은 마지막 작업에만 부여합니다.
- Minecraft API 변경, Java·Gradle·Loom 호환성 문제 또는 새 모델 형식이 발생하면 해당 부분을 수정한 뒤 검사를 다시 실행해야 합니다. 기존 게임 버전의 파일을 새 버전에 대신 설치하지 않습니다.

## 검증 항목

1. 순수 Java 테스트에서 음수 좌표, 섹션 경계, 최저·최고 높이 및 한국어 명령 충돌을 검사합니다.
2. 실제 서버에서 영역 양 끝, 1칸 바깥, 비대상 블록 및 48³ 전체를 채운 상태의 삭제량을 검사합니다.
3. 클라이언트에서 테스트 월드를 열고 철 광석과 심층암 철 광석을 놓습니다. 한국어 텍스트 명령으로 철 광석만 없어지는지 확인합니다.
4. Windows에서 패키지 내부의 Vosk JAR, 실제 모델과 해당 게임 버전의 JNA·Gson을 로드하고 무음 입력을 검사합니다. 실제 배포 파일을 쓰는 격리 설치와 오류 복구를 시험하고 완성된 WPF EXE를 엽니다.
5. 하드웨어 검증 시에는 기본 마이크·한국어 Windows 사용자 경로·권한 거부·장치 분리·음소거·월드 재접속·주변 소음을 별도로 확인합니다. 합성 발화 결과를 실제 사용자 음성 인식률로 해석하지 않습니다.

## 0.3.0: 전체 높이와 음성 HUD

Cube.split은 플레이어 Y와 무관하게 현재 차원의 minY~maxY 전체를 검사한다. 기존 가로 범위, 섹션 팔레트 검사, 서버 틱 예산 및 미로드 청크 제외 정책은 유지한다. AudioMeter는 16-bit LE PCM의 RMS dBFS를 −55~−8 dBFS 범위로 표시한다. Vosk partial 결과는 표시 전용이며 최종 결과에만 신뢰도 검사를 적용한다. 마이크 이벤트는 채팅 대신 전용 HUD에 표시한다.
