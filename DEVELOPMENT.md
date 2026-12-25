# Say It! 개발 및 검증

IntelliJ에서 소스를 바로 플레이하려면 [독립 개발 환경](INTELLIJ_DEV.md)을 참고하세요.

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
| 요청 | Names가 최종 인식 단어와 신뢰도를 확인합니다. 텍스트는 정확한 ID만, 음성은 일치한 키워드와 ID 묶음만 보냅니다. |
| 권한과 범위 | SayIt이 접속자와 권한을 확인합니다. 한 명당 한 작업, 서버당 최대 8작업입니다. 5틱 이내 중복 요청을 버립니다. |
| 삭제 | Cube는 음수 좌표와 높이 제한을 처리하고 가까운 섹션부터 정렬합니다. Sweep은 각 섹션의 팔레트로 불필요한 검사를 건너뜁니다. 한 번에 최대 16,384곳을 읽고 2,048곳을 씁니다. 서버 틱 전체의 목표 예산은 약 4ms입니다. 주변 갱신으로 이를 넘길 수 있습니다. |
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
3. 클라이언트에서 테스트 월드를 열고 철 광석과 심층암 철 광석을 놓습니다. 한국어 텍스트 명령은 철 광석만, 네트워크로 받은 ‘철’ 요청은 심층암 철 광석과 철 블록도 지우는지 확인합니다. 석탄 광석은 그대로이고 성공 시 채팅은 한 줄입니다.
4. Windows에서 패키지 내부의 Vosk JAR, 실제 모델과 해당 게임 버전의 JNA·Gson을 로드하고 무음 입력을 검사합니다. 실제 배포 파일을 쓰는 격리 설치와 오류 복구를 시험하고 완성된 WPF EXE를 엽니다.
5. 하드웨어 검증 시에는 기본 마이크·한국어 Windows 사용자 경로·권한 거부·장치 분리·음소거·월드 재접속·주변 소음을 별도로 확인합니다. 합성 발화 결과를 실제 사용자 음성 인식률로 해석하지 않습니다.

## 0.3.0: 전체 높이와 음성 HUD

Cube.split은 플레이어 Y와 무관하게 현재 차원의 minY~maxY 전체를 검사한다. 기존 가로 범위, 섹션 팔레트 검사, 서버 틱 예산 및 미로드 청크 제외 정책은 유지한다. AudioMeter는 16-bit LE PCM의 RMS dBFS를 −55~−8 dBFS 범위로 표시한다. Vosk partial 결과는 표시 전용이며 최종 결과에만 신뢰도 검사를 적용한다. 마이크 이벤트는 채팅 대신 전용 HUD에 표시한다.


음성 입력은 40ms 단위로 처리합니다. 발화 단서와 360ms 연속 저음량이 확인되면 Vosk의 최종 결과를 조기에 요청합니다. 그렇지 않으면 Vosk 기본 끝맺음을 사용합니다. 360ms는 오디오 조건이며 마이크부터 블록 삭제까지의 보장 시간은 아닙니다. 흔히 쓰는 재료·계열 키워드는 순정 한국어 이름을 포함 검색하고 나머지 정식 이름은 정확한 ID로 찾습니다. 조사와 함께 나오거나 인식기가 복합어를 나누어도 처리하고, 같은 위치에서는 가장 긴 유효 이름을 우선합니다. 중간 결과는 삭제 대상을 고르지 않습니다.

## 0.4.0

공식 번역 이름의 동일 ID 그룹과 단어 단위 키워드를 생성한다. 명시적 계열 외에는 긴 정식 이름 우선 규칙 유지. 음성 확정 기준 단음절 0.80, 최소 입력 80ms. 최대 8개 대기 요청을 수락 위치로 보존한다. 카운트다운 완료 시 모험 모드 및 인벤토리 초기화, 클라이언트 채팅 제거. 종료 시 이전 모드 복원, 아이템은 복구하지 않는다.

일상 별칭(낙엽·나뭇잎·잎)은 registry의 leaves와 leaf_litter를 함께 선택한다. 잔디·횃불·상자는 이름 외에도 내부 ID 계열을 검사한다. 클라이언트 GameTest에서 실제 배치한 잔디·바닥/벽 횃불·상자·잎을 연속 요청으로 지우고 비대상 돌과 채팅을 검사한다.

## 0.5.0

정식 이름도 예외 없이 포함 검색한다. 공식 한국어 이름의 모든 두 음절 이상 부분 문자열을 역색인하고 단독 한 음절 블록명과 명시된 계열을 확장한다. 음성 문법에는 모델에 실제 존재하는 추가 부분 단어만 등록한다. 단독 발화의 확정 신뢰도 기준을 완화하고 HUD에서 확정 실패를 분리한다. 전체 이름 포함 규칙을 게임의 실제 사전에서 대조하고, 사암·테라코타·심층암 및 상하 경계의 삭제를 게임 테스트로 검사한다. 패킷 제한을 초과하는 그룹은 분할한다.

## 0.5.1

카운트다운 진입 시에만 모험 모드로 전환한다. 60틱 완료 시 기존 인벤토리와 장비를 초기화한 뒤 서바이벌로 전환하며 음성 인식을 시작한다. 취소·종료 시 이전 게임 모드를 복원한다. 클라이언트 게임 테스트에서 카운트다운 중 모험 모드와 시작 후 서바이벌을 각각 검증한다.

## 0.5.2

확정 text 자체를 토큰화하여 키워드를 선택한다. result 배열의 conf 및 분할에 종속되지 않는다. 긴 이름 우선, 한 글자 단어 경계, 미확정 partial 제외 유지. 붙어 있는 두 음절 이상의 등록 이름도 탐색한다. 사용자 보고 발화 안산암 버시 뭐 및 저신뢰도 결과를 단위/클라이언트 게임 테스트에 추가한다.

## 0.5.3

한 음절 정식 이름 및 계열은 동일한 종성 발음군의 표기를 생성하고 2~3음절 이름은 마지막 음절의 대표 종성으로 추가 별칭을 만든다. 정확한 기존 키워드 우선, 별칭 충돌 시 대상 합집합, 텍스트 명령은 기존과 동일. Vosk 문법에 별칭 등록, 짧은 음성의 partial 미발생 시 520ms 정적 이후 최종화. 실제 클라이언트에서 흑 → 흙·거친 흙 삭제 및 흑요석 유지 검증.

## 0.5.4

음성 감지에 한해 기존 40ms RMS 경로를 유지하고 10ms PCM 보조 경로를 추가한다. 저음량/짧은 발화 감지, 최근 유휴 소음 하위 사분위 기준, 최소 20ms 유효 신호, 400ms 보조 구간 상한, 기존 360/520ms 정적 시간을 사용한다. 원래 PCM은 그대로 Vosk에 공급하며 모델/문법/이름 매칭은 변경하지 않는다. 단위 테스트는 약한 합성 PCM, 정적, 클릭, 배경 및 기존 종료 규칙을 검사한다.

## 0.5.5

Vosk 확정 결과로 기존 블록을 찾았으면 그대로 사용한다. 일치하는 블록 없이 확정된 짧은 발화에 한해 최근 PCM에서 유효 음량이 있는 10ms 구간으로 클립을 생성한다. 유효 음성 최소 50ms, 첫·끝 활성 구간 사이 최대 640ms, 앞뒤 문맥은 최대 각 120ms다. 여기에 SenseVoice Speech 이벤트와 단독 ‘흙’/‘흑’ 결과가 모두 있으면 기존 흙 계열을 사용한다. PCM은 메모리에서만 유지한다. 입력 일시 정지, 장치 재시작, 월드 이탈은 보조 클립에도 동일하게 적용한다. 기존 끝맺음의 360/520ms는 그대로다.

한국어 합성 음성 세 종류와 기존 합성 샘플을 합한 PCM 65개 재생에서 단독 ‘흙’ 1/4 → 3/4, ‘흑’ 2개를 추가 검출했다. 나머지 샘플에서 보조 로직 때문에 추가된 삭제 후보는 없었다. 추가 검출 네 건의 추론 시간은 벤치 PC에서 40~46ms였다. 기존 Vosk 자체의 오인은 그대로이며 사용자 실측 결과가 아니다. Windows 배포 검사에서는 완성된 JAR의 JNI, 고정 모델 해시 및 무음 처리를 검증한다.

## 0.5.6

Hybrid를 지원 플랫폼의 기본값으로 설정한다. config/sayit/voice-model.txt에 명시적인 모델 선택을 저장하며 미지원 플랫폼은 Vosk로 제한한다. 보조 모델이 로드되지 않으면 기존 인식 경로를 유지한다. 흙/흑 보조 인식과 Vosk 매칭 규칙에는 변경이 없다.

## 0.6.8-voice-lab.2 — experimental isolated syllable replay

No production release. `/sayit mic shortlab` is a TEST-only mode: a second deliberately narrow Vosk decoder shares the existing acoustic Model, with no SenseVoice load and no extra acoustic model. On an already finalized short clip it displays the normal result / narrow candidate, uncalibrated Vosk word confidence, and additional replay wall time. The runtime confidence threshold 0.80 is diagnostic only; narrow grammars can hallucinate targets, especially since the Korean Vosk vocabulary lacks `[unk]`. The short endpoint is active in this mode only. The TEST entry point has no deletion callback and LIVE logic stays unchanged. No recordings or speech transcripts are persisted by the new path.

Research evidence: the Zeroth-Korean corpus contains only 8 exact standalone 돌 tokens, 10 물, 131 문, 12 눈, 10 철 and zero 흙/금/잎 across its 115 speakers. This is not adequate for a standalone eight-class model. A separate two-recording public dictionary smoke test (HappyMidnight, CC BY-SA 4.0; inference only) found that the 9.3MB pretrained Zipformer tiny did not detect 물 or 눈 at any of five thresholds, whereas a Vosk narrow-grammar proxy recognized both. Six negative recordings failed to download (HTTP 429), so no false-positive rate can be concluded. The live shortlab grammar is a diagnostic candidate, not a verified improvement. See PR #23 and the action runs for further research.

### 0.6.8-voice-lab.3 — guarded short syllables in actual play
- LIVE microphone sessions initialize the same-model short decoder automatically, not only `/sayit mic shortlab`. No new weights, model download, or parallel recognition thread. Decode a bounded 50–640 ms voiced clip only when the broad decoder found a standalone target or a narrowly defined recovery opportunity.
- Eight targets: 돌, 문, 물, 눈, 흙, 철, 금, 잎. If a valid primary target conflicts with a strong narrow target, abstain rather than redirect. A blank broad final requires corroborating partial text plus a finalized narrow target; an exact known near-neighbor with no primary match requires the higher heuristic score (0.98). Ordinary compounds and other accepted keywords keep the existing path. Native errors fall back to the existing recognizer.
- A short target partial can advance the sensitive endpoint from 360 ms to 200 ms of quiet; the ordinary path and other words retain their original timing. This is a configured endpoint change, not a measured end-to-end latency improvement.
- Scores are uncalibrated; the recognizers share an acoustic model and the Korean lexicon lacks a usable unknown token. Speech from an actual player's microphone, false-positive rates, latency and FPS still need validation. The artifacts are preview JARs for real play with normal destructive semantics, not launcher production releases. Use a disposable world.
