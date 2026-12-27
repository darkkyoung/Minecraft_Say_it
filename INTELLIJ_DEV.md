# Say It! — IntelliJ IDEA 개발 환경 (Minecraft 26.4)

이 프로젝트는 독립 실행됩니다. FILAMENT, 별도 런처, 통합 팩 없이 Fabric Loom으로 현재 소스를 직접 실행합니다.

## 첫 설정 (Windows)

1. IntelliJ IDEA에서 **Get from VCS / Clone Repository**를 선택하고 `https://github.com/darkkyoung/Minecraft_Say_it.git`을 복제합니다.
2. Git 브랜치 메뉴에서 원격 `origin/voice-kws-real`를 체크아웃하고 로컬 추적 브랜치 `voice-kws-real`를 선택합니다. 프로젝트의 루트 `build.gradle`을 Gradle 프로젝트로 열고 신뢰합니다.
3. **File → Project Structure → Project SDK**에서 **JDK 25 (Temurin 25, x64)**를 지정합니다. 없으면 Download JDK로 설치합니다.
4. **Settings → Build, Execution, Deployment → Build Tools → Gradle**에서 Gradle 배포는 **Wrapper**, Gradle JVM은 **JDK 25**로 선택합니다. Gradle 프로젝트를 동기화합니다. 별도의 전역 Gradle 설치는 필요 없습니다.
5. 상단 실행 구성에서 **Say It! - Minecraft Client**를 고르고 ▶ Run을 누릅니다. 첫 실행에는 Gradle, Minecraft, Fabric과 게임 에셋 다운로드가 필요합니다. 새 테스트 월드에서 진행합니다.

게임과 개발용 월드/설정은 이 프로젝트의 `run/`에 저장됩니다. 기존 `%APPDATA%\.minecraft`이나 다른 모드의 저장 폴더를 사용하지 않습니다. `run/`, `build/`, `.gradle/`, `.idea/`는 Git에 올리지 않습니다. 개발 저장도 중요한 월드는 별도 백업하세요.

## 반복 테스트

- 실행 중이면 먼저 개발 게임을 정상 종료합니다.
- IntelliJ에서 **Git → Update Project (Ctrl+T)**, 필요하면 Gradle 새로고침, ▶ Run. 현재 브랜치의 최신 소스가 자동으로 컴파일되어 실행됩니다. 공식 Minecraft Launcher를 다시 켤 필요가 없습니다.
- 직접 수정했다면 **Ctrl+K** (Commit), **Ctrl+Shift+K** (Push)로 기존 GitHub 워크플로를 사용합니다. 작업 브랜치/PR과 버전별 릴리스 정책을 유지합니다.
- 수정된 Java 클래스의 일부는 디버그 HotSwap이 가능하지만 새로운 등록/믹스인/클래스 구조 변경은 개발 클라이언트 재실행이 필요할 수 있습니다. 리소스 변경은 빌드 후 F3+T로 반영 가능한 경우가 있으며 정상 재실행이 확실한 방법입니다.
- 실행 구성 대신 프로젝트 터미널의 PowerShell에서 직접 실행할 수도 있습니다.

```powershell
.\gradlew.bat runClient
.\gradlew.bat build
```

macOS/Linux는 `./gradlew runClient`입니다. Voice JNI 지원 플랫폼 등 기존 모드 제한은 그대로입니다.

이 설정은 개발용입니다. 독립 EXE/JAR 배포 워크플로, 공개 설치 경로, 게임 규칙, 버전 번호는 바꾸지 않습니다. 기존 자동 배포는 대상 브랜치에 대한 원래 정책을 계속 따릅니다.

### Say It! 음성 환경

`runClient`는 첫 실행 전에 공식 Vosk 한국어 모델 ZIP을 SHA-256으로 확인해 `run/config/sayit/`에 둡니다. 기존 런처 없이 게임의 ModelFiles가 압축을 풉니다. Sherpa-ONNX JNI/API도 개발 클래스패스에 들어갑니다. Hybrid의 SenseVoice 모델(약 239 MB)은 기존 방식대로 마이크 활성화 시 준비됩니다. 마이크 기기/권한에 문제가 있으면 Windows 입력 설정을 확인하세요.

26.4.1은 이 브랜치의 기존 CI 매트릭스에서도 빌드·검증합니다. 일반 개발 실행 기본값은 26.4이며 다른 버전용 의존성을 임의로 섞지 않습니다.
