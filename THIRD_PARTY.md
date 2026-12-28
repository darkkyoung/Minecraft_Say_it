# 외부 구성 요소

- [Vosk API](https://github.com/alphacep/vosk-api) 0.3.45 — Java 바인딩과 네이티브 라이브러리를 모드 JAR에 중첩합니다. [Apache License 2.0](https://github.com/alphacep/vosk-api/blob/master/COPYING)
- [Vosk 한국어 소형 모델](https://alphacephei.com/vosk/models) — `vosk-model-small-ko-0.22.zip`. EXE 설치 시 공식 배포처에서 직접 내려받으며 수동 설치 ZIP에는 공식 원본을 Apache License 2.0 고지와 함께 동봉합니다. SHA-256 `eea36124087fed26c59996a4761519458e3bd185e8ea9d9865ad8760c4a1d989`.
- [Fabric](https://fabricmc.net/) — Loader와 Fabric API, 관련 라이브러리는 공식 Fabric 저장소에서 받습니다. 수동 설치 ZIP의 Fabric API 원본 JAR은 Apache License 2.0 고지와 함께 동봉하며 Loader는 공식 설치기를 사용합니다. Minecraft 실행 파일, 언어 자료 및 월드는 배포하지 않습니다.
- [Microsoft .NET](https://github.com/dotnet/runtime/blob/main/THIRD-PARTY-NOTICES.TXT) 10 및 WPF — Windows x64 런처에 런타임이 포함됩니다.
- 설치기의 전송, 경로 검사, 설치 복구, 공식 런처 탐색은 같은 소유자의 [Bed Defense 설치기](https://github.com/darkkyoung/Minecraft_BedDefense/tree/1688ae02815b95a8e8c43439f0031268df757c2e/launcher)를 바탕으로 구현했습니다. 설치 경로·상태·프로필은 Say It! 전용입니다.

- [sherpa-onnx 1.13.2](https://github.com/k2-fsa/sherpa-onnx/releases/tag/v1.13.2) — Java API와 Windows·Linux x64 JNI 및 ONNX Runtime을 모드 JAR에 포함합니다. [Apache License 2.0](https://github.com/k2-fsa/sherpa-onnx/blob/v1.13.2/LICENSE)과 [ONNX Runtime 1.24.4 MIT 라이선스](https://github.com/microsoft/onnxruntime/blob/v1.24.4/LICENSE), 해당 제3자 고지는 JAR의 `META-INF`에 있습니다.
- [FunAudioLLM SenseVoiceSmall](https://huggingface.co/FunAudioLLM/SenseVoiceSmall) — [FunASR 모델 라이선스](https://huggingface.co/FunAudioLLM/SenseVoiceSmall/blob/main/LICENSE). 선택형 ‘흙’ 보조 인식에 [k2-fsa의 한국어 지원 int8 ONNX 변환본](https://huggingface.co/csukuangfj/sherpa-onnx-sense-voice-zh-en-ja-ko-yue-2024-07-17/tree/2365baeacb507f821a0c8120fcee3d484dba7a07)을 사용합니다. 가중치는 모드와 함께 배포하지 않으며 사용자가 보조 모델을 선택할 때 직접 받습니다.
