# jmk-autoplay-hud: JMK AutoPlay 확장 (HUD · 계기판 길안내)

An add-on NEMESIS package for Korean Gen5W head units (developed on a 2023 Ioniq 5, NEEV.KOR 260902). It sits on top of
JMK Wireless AutoPlay (`jmk-autoplay`, which turns the stock wireless features on) and gives the car two things:

- **Android Auto and CarPlay turn-by-turn on the stock cluster and HUD** (direction pictures, distance, the near-turn
  bar, road and destination names, lanes, remaining distance and arrival time).
- **The CarPlay Bluetooth bridge** that wireless CarPlay needs on the Korean firmware, with now-playing and call state.

**Licence: AGPL-3.0** (`LICENSE`). Nothing in this package is obfuscated. No code of it goes into any other JMK package,
and none of theirs into it. Source: https://github.com/JMK-labs/jmk-autoplay-hud.

## Where it comes from

A fork of the NEMESIS community package `projection.tbt` and HMG Leafia Plus (GPL-3.0: bridge, recipes, `lpatch`), with
rules ported and adapted from an AGPL-3.0 Korean-firmware mod code base for the near-turn behaviour, the cluster distance
bar and the Korean turn pictures. The full list of upstream projects, versions, licences and what was taken from each is
in `NOTICE.md`; every ported source file carries its own header. The patch data, the install journal, the
tamper-safe restore, the settings bridge and the MAP menu side are JMK's own; which patch fits which firmware is decided by Wireless AutoPlay when the package is installed.

## What it supports

| | Android Auto | CarPlay |
|---|---|---|
| Turn picture on the cluster and HUD (stock Korean numbers, ramps, forks, expressway in / exit) | yes | yes |
| Distance, road name, destination, remaining distance, arrival time | yes | yes |
| Near-turn big picture and distance bar (350 m, 1050 m on an expressway) | yes | yes |
| Lanes as the phone shows them (white, blue for the lane to use, grey) | where the app sends them | yes |
| Guidance clears at once when the phone disconnects or the session ends | yes | yes |
| Bridge for wireless CarPlay, now playing and call state | | yes |

Cars (by `ro.build.product`, each target rebuilt from the app on the car only when that file has exactly the original md5):

| Group | Cars |
|---|---|
| Hyundai Ioniq 5 Korea | NEEV.KOR 260902 (turn-by-turn and bridge); older V037 firmware (turn-by-turn) |
| Hyundai | Ioniq 6, Sonata DN8 / DN8 Hybrid, Santa Fe TM facelift, Avante and Avante N facelift, Avante Hybrid, Tucson and Tucson Hybrid, Palisade LX2, Genesis G70 facelift |
| Kia | EV6 Korea, K5 / K5 Hybrid, K7 Premier, K8 / K8 Hybrid, Seltos, Sorento / Sorento Hybrid, Stinger, Niro Hybrid, Mohave, Soul EV, Carnival KA4 (older firmware, turn-by-turn), Sportage Hybrid NQ5HEV (older firmware V038, turn-by-turn) |
| Other markets | Ioniq 5 US / Canada, EV6 US / Canada, Kia Sportage (US) |

**Car-tested** (by us or reported by owners): the Ioniq 5 Korea NEEV.KOR 260902 (our development car) and the cars owners
have confirmed in their reports. Everything else in the table is built for that car's firmware and checked on the
Mac (md5, patch, dexopt); it is **not car-tested** until an owner reports it. The release notes in git
history say which build was driven. A car whose files are not exactly a known stock set is left unchanged
(`state=locked`, with the reason in the status).

## Releases (results)

- **1.0.6**: **안드로이드 오토**: 길안내 중 순정 내비 안내가 꺼지지 않은 경우 다시 끕니다. 길안내가 끝나거나 연결이 끊기면 원래대로 돌아옵니다. **카플레이 화면 크기**: 최신 NEMESIS에서 크기 조절이 적용되지 않던 문제를 고쳤습니다. **카플레이 차선**: 차선 아래에 다음 회전까지의 거리가 표시되던 부분을 뺐습니다. 회전 화살표 옆 거리는 그대로 표시됩니다. Wireless AutoPlay 2.0.6 이상이 필요합니다.
- **1.0.5**: **안정성**: 재부팅 뒤 드물게 다른 앱이나 시스템 기능이 함께 종료될 수 있던 문제를 고쳤습니다. **차선**: 순정 차선 아래 남은 거리(m)를 표시하고, 교차로를 지날 때까지 차선을 유지합니다. 우회전 전용 차로의 추천 차선도 고쳤습니다. **회전 안내**: "우회전 우회전" 같은 겹침을 없애고 읽기 쉬운 순서로 바꾸었습니다. 지하차도 · 고가차도 아이콘이 사라지지 않습니다. **★ 버튼**: 안드로이드 오토나 카플레이가 연결된 상태에서 누르면 팝업 없이 바로 프로젝션 화면으로 돌아갑니다. **처음 연결 시 음악 재생 끄기**: 연결할 때 차가 음악을 자동으로 재생하지 않게 합니다(기본 꺼짐). **카플레이**: V040 일부 차종의 무선 연결 문제와 무선 분할 화면 폭을 고치고, 화면 크기 네 단계를 지원합니다. **통화**: 안드로이드 오토 통화 연결이 끊긴 뒤 블루투스 핸즈프리가 다시 붙지 않던 문제를 고쳤습니다. Wireless AutoPlay 2.0.4 이상이 필요합니다.
- **1.0.4**: # HUD · 계기판 1.0.4 **차선**: 순정 차선 아래 남은 거리(m)를 표시하고, 교차로를 지날 때까지 차선을 유지합니다. 우회전 전용 차로의 추천 차선도 고쳤습니다. **회전 안내**: "우회전 우회전" 같은 겹침을 없애고 읽기 쉬운 순서로 바꾸었습니다. 지하차도 · 고가차도 아이콘이 사라지지 않습니다. **★ 버튼**: 안드로이드 오토나 카플레이가 연결된 상태에서 누르면 팝업 없이 바로 프로젝션 화면으로 돌아갑니다. **처음 연결 시 음악 재생 끄기**: 연결할 때 차가 음악을 자동으로 재생하지 않게 합니다(기본 꺼짐). **카플레이**: V040 일부 차종의 무선 연결 문제와 무선 분할 화면 폭을 고치고, 화면 크기 네 단계를 지원합니다. **통화**: 안드로이드 오토 통화 연결이 끊긴 뒤 블루투스 핸즈프리가 다시 붙지 않던 문제를 고쳤습니다. Wireless AutoPlay 2.0.4 이상이 필요합니다.
- **1.0.3**: 1.0.2에서 안드로이드 오토의 HUD · 계기판 길안내가 적용되지 않던 문제를 고쳤습니다. Wireless AutoPlay 2.0.3 이상이 필요합니다.
- **1.0.2**: 길안내가 HUD와 계기판으로 제대로 전달되는지 확인하는 진단 기록을 추가했습니다. Wireless AutoPlay 2.0.3 이상이 필요합니다.
- **1.0.1**: 추천 차선(베타) 개선으로 회전 교차로에 가까워졌는데 직진 차로가 파란색으로 남아 있던 경우를 줄였습니다(순정 내비 차선 거리가 있는 경우 회전 방향에 맞는 차로로 제때 바뀌어 표시됩니다). 향후 출시되는 새 펌웨어를 포함해 국내 Gen5W 전 차종에서 설치할 수 있으며, 호환되지 않는 앱은 자동으로 순정 상태로 유지되고 앱이 반복해서 종료되면 P단에서 순정으로 되돌립니다. Wireless AutoPlay 2.0.2 이상이 필요합니다.
- **1.0.0**: 안드로이드 오토 길안내 화살표 깜빡임 · 거리 불일치 · 도착 후 도로명 잔류를 고치고, 회전을 마칠 때까지 차선 안내가 유지되도록 개선했습니다. 카플레이 카카오내비 추천 차로를 파란색으로 표시하고 교차로 차선 잔류 · 거리 불일치를 고쳤으며, 일부 V038 차종(스포티지 · K8 하이브리드 · 카니발) 카플레이 길안내를 추가했습니다. 차 펌웨어 업데이트 후 주차(P단) 중 자동 재적용, 길안내 종료 시 순정 화면 즉시 복귀, 핵심 엔진 확대(차에서 직접 만들어 적용하는 앱 파일 47개 → 61개) 및 적용 후 정상 실행 확인을 넣었습니다. Wireless AutoPlay 2.0.0 이상과 JMK 런처 메뉴 3.9.3 이상이 필요합니다.
- **0.8.5**: 일부 차종(V040 펌웨어)에서 HUD를 설치하면 안드로이드 오토와 순정 내비가 실행되지 않던 문제를 고쳤습니다.
- **0.8.4**: 일부 V040 차종에서도 안드로이드 오토 6.1 버전 선택이 정상적으로 적용되도록 고쳤습니다. 이 차종은 기본 버전도 1.4에서 1.6으로 바뀝니다. 안드로이드 오토 추천 차선 안내(베타)에서 직진 통과 구간과 회전 전용 차로(포켓차로) 표시를 더 보기 좋게 다듬었습니다. JMK 런처 메뉴 3.9.3 이상과 Wireless AutoPlay 1.4.4 이상이 필요합니다.
- **0.8.3**: 설치 패키지 용량을 크게 줄이고 설치 구조를 가볍게 정리했습니다(약 23MB → 7.6MB). JMK 런처 메뉴 3.9.2와 함께 서버에서 내려주는 추천 차선 보정값을 받아 적용할 수 있습니다. 추천 차선 안내의 정확도를 높이기 위한 비교 · 개선 기반을 넣었습니다. Wireless AutoPlay 1.4.3 이상이 필요합니다.
- **0.8.2**: V040 소프트웨어의 일부 차종에서 카플레이 · 안드로이드 오토 길안내를 계기판 · HUD에 띄울 수 있도록 준비했습니다. 차종마다 서버에서 차례로 켭니다(Wireless AutoPlay 1.4.2 이상). Wireless AutoPlay 1.4.2 이상이 필요합니다.
- **0.8.1**: 안드로이드 오토 길안내 중 폰이 차선 정보를 보내지 않으면, 순정 내비게이션의 차선 정보를 계기판 · HUD에 띄울 수 있습니다. 설정 › AutoPlay › 안드로이드 오토에서 켭니다(처음에는 꺼짐). 함께 '추천 차선 예측하기(베타)'를 켜면 회전 방향과 남은 거리에 맞는 차선을 골라 표시합니다. 실제와 다를 수 있습니다. JMK 런처 메뉴 3.9.1의 길안내 1순위 · 2순위 설정을 따릅니다. 카플레이 회전교차로 안내에 나가는 방향 그림을 표시합니다. 회전 안내 단어를 켠 경우, 카플레이 톨게이트 구간에 요금소 그림을 표시하고, 안드로이드 오토에서도 고가차도 · 지하차도 · 요금소 그림을 표시합니다. HUD 한 줄에 다 들어가지 않는 긴 도로명을 낱말을 자르지 않고 줄여서 보여 줍니다. 경로를 다시 찾는 동안 지난 회전 그림을 지웁니다. 카플레이에서 다음 안내로 넘어갈 때 앞 안내의 거리가 잠깐 남던 문제를 고쳤습니다. Wireless AutoPlay 1.4.1 이상이 필요합니다.
- **0.7.0**: 0.6.8·0.6.9에서 일부 차량의 무선 안드로이드 오토 연결이 시작되지 않던 문제를 고쳤습니다. Wireless AutoPlay 1.3.5 이상이 필요합니다.
- **0.6.9**: 안드로이드 오토 네이버지도에서 분기·회전·도로명 변경 구간 안내가 끊기지 않고 이어집니다. 카플레이 네이버지도에서 차선 안내와 고속도로 분기 그림이 안정적으로 유지되며, 거리 표시와 지나친 회전 정리가 더 정확해졌습니다. 동작 안정성을 높였습니다. Wireless AutoPlay 1.3.4 이상이 필요합니다.
- **0.6.8**: 회전을 지난 뒤 다음 안내로 넘어갈 때 화면이 번갈아 바뀌던 문제와 끄기 스위치가 안 먹던 문제를 고쳤습니다. HUD 남은 거리가 멀 때 km 단위로 자연스럽게 표시되도록 고치고, 좁은 화면(800폭)의 안드로이드 오토 화면 비율을 개선했습니다. 무선 안드로이드 오토 음질과 연결 안정성을 보강하고, 핸들 통화 버튼의 길게 누르기·짧게 누르기 동작을 개선했습니다. 카플레이와 안드로이드 오토를 오갈 때 재연결·오디오 끊김을 줄이고, 카플레이 로터리와 고속도로 분기 안내 표시를 보강했습니다. 프로젝션 길안내가 끝난 뒤 계기판 안내가 비어 보이지 않도록 복원 처리를 보강하고, 유선 안드로이드 오토에서 긴 한글 도로명이 깨지지 않도록 고쳤습니다. 기록 저장과 삭제 뒤 설정 정리를 더 안정적으로 고쳤습니다. Wireless AutoPlay 1.3.3 이상이 필요합니다.
- **0.6.7**: 회전을 지난 뒤 다음 안내가 없으면 계기판과 HUD의 안내 칸을 비웁니다. 안드로이드 오토 버전 설정을 따릅니다. 설치가 더 빠르고 안정적입니다. Wireless AutoPlay 1.3.2 이상이 필요합니다.
- **0.6.6**: 안드로이드 오토에서 회전을 지난 뒤 다음 안내가 오기 전까지 계기판과 HUD에 직진 안내와 남은 거리가 나옵니다. Wireless AutoPlay 1.3.1 이상이 필요합니다.
- **0.6.4**: 삭제할 때 남던 기록 파일까지 지웁니다. 무선 CarPlay를 연결할 때 핫스팟을 한 곳에서만 켜도록 정리했습니다. 느린 차에서 설치 중 준비 단계가 시간 초과로 멈추던 문제를 고쳤습니다. Wireless AutoPlay 1.2.7 이상이 필요합니다.
- **0.6.3**: 삭제할 때 안정성을 높였습니다. MAP 메뉴가 없어도 기본 설정으로 동작합니다. 안드로이드 오토 길안내에서 회전교차로가 가까울 때 시계 방향 그림이 나오던 것을 반시계 방향 그림으로 고쳤습니다. Wireless AutoPlay 1.2.0 이상이 필요합니다.
- **0.6.2**: 길안내를 쓸 수 있는 펌웨어가 늘었습니다. V040 펌웨어 차에서도 Android Auto · CarPlay 길안내와 CarPlay 차선 안내, 무선 CarPlay를 지원합니다. Wireless AutoPlay 1.1.0 이상이 필요합니다.
- **0.5.1**: 예전 HUD를 쓰던 차에서 새 HUD가 설치되지 않던 문제를 고쳤습니다.
- **0.5.0**: 계기판과 HUD에 늘 같은 길안내가 나오도록 고쳤습니다. 갈림길 · 진입로 화살표가 계기판과 HUD에서 같은 방향으로 나옵니다. CarPlay에서 차선 안내를 지금 회전에 맞는 것만 보여 줍니다. 앞뒤 회전의 차선이 잘못 보이던 경우가 줄어듭니다. CarPlay(네이버 지도 등)에서 길안내 그림이 멈추던 문제를 고쳤습니다. 고가차도 옆길 등 시설 안내가 가까워져도 순정과 같은 그림으로 나옵니다. 설치가 맞지 않는 차에서는 순정 그대로 두고, 옛 버전에서 옮길 때 더 안전하게 바꿉니다. 설치 직후 잘못 나오던 오류 안내를 없앴습니다. Wireless AutoPlay 1.0.0 이상이 필요합니다.
- **0.3.15**: 새 펌웨어(V040)를 쓰는 차에서도 계기판 길안내가 나오도록 지원을 추가했습니다.
- **0.3.13**: 네이버 지도 등에서 추천 차선이 1초 만에 사라지던 문제를 고쳤습니다.
- **0.3.12**: 길안내 기록을 정리했습니다. 화면은 달라지지 않습니다.
- **0.3.11**: TMAP · 카카오내비에서 카플레이 중 추천 차선이 보이지 않던 문제를 고쳤습니다. 길안내 앱이 현재 구간의 차선을 주지 않는데 먼 갈림길의 차선이 뜨던 문제와, 교차로를 지난 뒤에도 차선이 남아 있던 문제를 줄였습니다. 회전 안내 단어를 켜면 카플레이 길안내에서 지하차도 · 고가차도 진입과 옆길을 계기판과 HUD에 전용 그림으로, 계기판에는 '지하차도 진입' · '고가차도 진입' 글자로도 알려 줍니다. 무선 카플레이 중에는 이제 순정처럼 폰 블루투스 연결을 끊습니다. 유지하려면 런처 메뉴 3.0.5부터 설정 › HUD의 '블루투스 연결 끄기'를 끄면 됩니다.
- **0.3.9**: 계기판 길안내의 도로명 앞에 '좌측 방향' · '좌회전' 같은 말을 붙일 수 있습니다. 런처 메뉴 › 설정 › HUD의 **회전 안내 단어**로 켭니다(런처 메뉴 3.0.3부터, 기본 꺼짐). 예전 HUD가 깔려 있어 새 버전을 받지 못하던 일부 차종(셀토스 부분변경 등)도 옮길 수 있게 했습니다. 길안내 문구에 지하차도 · 고가 · 터널이 나오는지 종류만 집계해 보냅니다. 문구 자체는 보내지 않습니다.
- **0.3.8**: 길안내가 멈추거나 차선이 다른 지점 것으로 보이는 문제를 찾기 위해, 오류 보고가 켜져 있으면 이상이 감지된 순간의 앞뒤 기록을 자동으로 보냅니다. 길 이름 · 주소는 보내지 않습니다.
- **0.3.7**: 설치 중 필요한 파일을 읽지 못하면, HUD가 빠진 채로 설치를 마치지 않고 설치 실패로 알립니다. 잠시 뒤 다시 설치하면 됩니다. 부팅했을 때 HUD가 적용되지 않은 상태이면 상태 화면에 알립니다. 안드로이드 오토 화면 밀도 195를 지원합니다.
- **0.3.6**: 길안내 중 다음 안내(예: 300 m 앞 우회전)를 런처 메뉴 3.0 메인 화면에 보여 줄 수 있게 합니다. HUD · 계기판 아이콘이 새로 바뀌었습니다.
- **0.3.5**: 설치 직후 다시 시작하기 전에 "설치 실패"로 잘못 알리던 문제를 고쳤습니다. 이제 다시 시작할 때까지는 "다시 시작 필요"로 보입니다. 안드로이드 오토 **화면 밀도**와 **무선 음악 끊김 줄이기**를 AutoPlay 설정에서 고를 수 있습니다. 고르지 않으면 순정 그대로입니다. 카플레이 길안내에서 AR 거리 막대와 갈림길 방향 그림이 더 알맞게 나오고, 무선 카플레이를 다시 연결한 뒤에도 길안내가 이어집니다. NEMESIS 1.17.1 이상이 필요합니다. 1.17.0이면 설치하지 않고 업데이트가 필요하다고 안내합니다.
- **0.3.3**: NEMESIS 1.17에서 시스템 파일을 수정하지 않고 설치됩니다. 카플레이 길안내 중 내비 앱이 보내는 차선 안내를 계기판·HUD에 표시합니다. 경로를 다시 찾거나 앱을 바꿀 때 길안내가 꺼지던 문제를 고쳤습니다. 확인되지 않은 시스템 파일이 있는 차에는 설치하지 않습니다. 길안내가 끝난 이유와 차선 정보를 받은 횟수를 하루 한 번 집계해 보냅니다.
- **0.3.1**: Installs through NEMESIS 1.17 LivePatch: no file in /system is edited.
- **0.2.6**: Wireless CarPlay keeps the phone's Bluetooth connected.
- **0.2.5**: HUD DiPO bridge: a local JMK service (`jmk.core`) decides how the route display proceeds.
- **0.2.3**: 업데이트할 때 바뀌는 순정 앱만 다시 시작합니다.
- **0.2.2**: 안드로이드 오토 길안내가 직진 구간에서 꺼졌다 켜졌다 하지 않습니다. 계기판으로 넘기는 안내 문구의 길이를 기록합니다(문구 내용은 기록하지 않습니다).
- **0.2.1**: no change in behaviour (internal cleanup).
- **0.2.0**: HUD DiPO bridge: at the point where Leafia starts the car hotspot it asks a local JMK service (`jmk.core`) first and skips its own start when the service answers that it should (the hotspot is already on or being started, or the car's settings keep it off) — readable in the public HUD source.
- **0.1.38**: 펌웨어를 업데이트한 차에서 삭제 · 업데이트할 때 예전 펌웨어의 파일로 되돌리지 않습니다. 스포티지 하이브리드(이전 펌웨어 V038)에서 계기판 · HUD 길안내가 설치됩니다.
  Technical: an `.odex` now counts as ours only by its own md5 (the made list) once the firmware fingerprint differs from the one recorded at install,
  so an uninstall or an update never writes the old firmware's stock odex over a new one (the file is left as it is and reported).
  New by-code profile `krq`: Kia Sportage Hybrid Korea NQ5HEV V038 (260604), turn-by-turn only. Its GPM, DiPO and Navigation code is the
  Ioniq 5's with other ProGuard names, so each result is the Ioniq 5's build; no bridge and no library part (their files were not available to prove them).
- **0.1.37**: 카플레이 영상이 잠깐 끊겨도 연결이 유지됩니다.
  Technical: on the stock `libCarPlayCore.so` md5 ef49c09b (the Korean Ioniq 5 260902 build) `recipes/carplay-core-frames-ef49c09b.recipe`
  (from the Open-HMG wireless CarPlay + Android Auto mod, AGPL-3.0) lets `ProcessFrames` wait 10 s for a video frame instead of
  about 200 ms, so a short Wi-Fi stall no longer ends the stream. Five bytes of the file change; any other build of the file is
  left alone (the whole-file md5 is checked first), and uninstall puts the original back.
- **0.1.36**: 길안내만 설치된 차종에서도 카플레이 고속도로 진입 · 출구 그림이 순정 내비처럼 표시됩니다.
  Technical: the turn-by-turn-only DiPO results (no bridge part) carried the CarPlay far-icon table of the Korean-firmware mod
  code base with its US numbers. `src/tbt/cpstock.sh` puts eleven constants of that table back to the car's own stock values
  (on-ramp 172 to 160, expressway exit 82 / 81 to 165 / 164, the eight left-hand roundabout rows 96..107 to 192..203) and
  changes nothing else: no hook, no class, no log line. The bridge, Android Auto and Navigation results are 0.1.34's.
- **0.1.35**: no change in behaviour. Documentation and source headers now describe the AGPL-3.0 Korean-firmware mod code base in neutral words. The patched files are byte-identical to 0.1.34.
- **0.1.34**: highway entry / exit, fork and ramp pictures look like the stock navigation.
- **0.1.33**: the near-turn distance bar of the phone's guidance shows on the cluster like the stock one.
- **0.1.32 / 0.1.28 / 0.1.20 / 0.1.12 / 0.1.10 / 0.1.7**: the wireless CarPlay bridge and guidance reach more cars
  (Kia K5 / Sorento / K7 / Stinger / Mohave / Seltos / Soul EV / Niro, Hyundai Avante / Tucson / Santa Fe / Sonata /
  Palisade, Ioniq 6, EV6, G70) when their framework files match a verified set.
- **0.1.31 / 0.1.27 / 0.1.26 / 0.1.25 / 0.1.24 / 0.1.23**: installs and updates finish on every car, also after a full
  remove and reinstall or an interrupted install; every original is kept by md5 and restored byte for byte.
- **0.1.30**: CarPlay lane guidance is drawn as on the phone, on the cluster and the HUD.
- **0.1.22 / 0.1.21**: wireless CarPlay starts for an iPhone whose Bluetooth data has not arrived yet.
- **0.1.19**: guidance disappears at once when Android Auto or CarPlay drops or ends.
- **0.1.18 / 0.1.13**: wireless CarPlay now playing and call state keep updating.
- **0.1.16 / 0.1.14**: turn-by-turn on the older Korean firmware (V035 / V037).
- **0.1.11**: the near-turn picture no longer flips at the window edge, and the next turn's picture no longer flashes
  when a map app sends a new maneuver with the old distance.

Test commands and rebuild scripts for each of these are under `test/` and `src/tbt/`.

## Install, update, uninstall

- **preinstall**: a first install needs `jmk-autoplay` installed and refuses next to another phone-projection package
  (Leafia, the upstream NEMESIS projection packages, Evergreen, 단풍, another Korean-firmware wireless mod, aa.usbwifi, an HMG-API mod).
  An update always goes ahead.
- **postinstall**: the gate checks every target first; a file that is neither the original nor ours: `state=locked`,
  nothing changed. Then everything is rebuilt into `/data/nemesis/jmk-autoplay-hud/build`, the originals go to
  `/data/nemesis/backups/jmk-autoplay-hud` (md5-checked), the enabled apps among them are stopped, the files go in
  (beside + rename), odex rewritten with dexopt, dalvik-cache cleared/filled where root may, the apps started again.
  Any failure puts every original back (`state=failed`). Then `state=reboot`: restart the head unit.
- **update** (NEMESIS runs the old preuninstall with the new package staged): the patched files stay; the new
  postinstall rebuilds only what changed.
- **uninstall**: every original back byte-identical (md5-checked), the converter removed, the `persist.leafia.*`
  switches cleared, our state removed. Restart the head unit.
- **/system is never made read-only.** dalvik-cache entries that root cannot remove (adb's root has no capabilities)
  are only logged: Dalvik rebuilds a stale entry at boot, and a stock apk runs from its odex.

Log: `/data/nemesis/jmk-autoplay-hud.log`. By hand: `sh /data/nemesis/apps/jmk-autoplay-hud/bin/status.sh`.

## Status interface (for the JMK MAP menu's root daemon)

`/data/nemesis/jmk-autoplay-hud/status`, `key=value` lines:

| key | values |
|---|---|
| `ver` | package version |
| `state` | `locked` (nothing changed, see `reason`) · `reboot` (patched, restart needed) · `active` (a later boot found every patched file in place) · `failed` (see `reason`) |
| `set` | patch set (`neev_kr`, ...) or empty |
| `patched` | what is patched now: `gpm,navi,lib,iap2,dipo,pp,audio,core,utils,conv` (those that apply) |
| `reason` | one line, why locked / failed |
| `knobs` | the menu config keys this set's builds read (the menu hides the others) |
| `warn` | e.g. dalvik-cache entries left |

0.1.19: "계기판 길안내 지우기" is `am broadcast -a com.jmk.hud.TBT_CLEAR` from the root daemon (no extras; both patched
apps answer it once their service has started, so a version or set without our GPM / DiPO build simply ignores it).

## Settings bridge

The settings service (`svc/hud.sh`, NEMESIS `[service]`) reads `/data/local/tmp/jmk-autoplay-hud/config` (written by
the MAP menu's daemon) at start and whenever it changes (checked every 5 s), and sets the switches the patched apps
read. Missing or invalid values give Leafia r8's defaults.

| config key | switch | values | read by (neev_kr) |
|---|---|---|---|
| `log` | `persist.leafia.log`, `persist.leafia.lane.log` | 1 → `1`, 0 → `0` (default 1) | HKMC_GPM, HKMC_Navi_ExSL, HKMC_DiPO (bridge), Iap2ServerApp (bridge) |
| `lane_dist` | `persist.leafia.lane.dist` | 1 → `label`, 0 → `off` (default label) | HKMC_GPM, HKMC_Navi_ExSL, HKMC_DiPO (bridge) |
| `cp_lanes` | `persist.leafia.cp.lanes` | 1 → `1`, 0 → `0` (default 1) | Iap2ServerApp (bridge) |

Every other key of the menu (on_cluster, on_hud, phones, look, ar_dist, ar_speed, unknown_turn, roundabout, bar,
bar_ref, dist_round, lanes, road_name, dest_name, hud_road, aa_name_hold, hud_next, hud_junction, hud_lanes,
reroute_text, idle_clear_min, app_change_restart) has no switch in these builds. The other sets' builds read none of
these switches. Leafia's retired or not-shipped switches (lane.src/hl/mode/gauge/dim/gate, turn.split, tbt.standard,
owner.r4bridge, delete.aa) are cleared when set, so the apps run with their defaults.

## Build and test (Mac)

    python3 lp/build_lp_package.py                    # dist/test/jmk-autoplay-hud-<v>-lp.zip (--release: dist/release)
    bash test/check-scripts.sh                        # syntax (mksh if present, else bash/sh/ksh), banned commands
    bash lp/test/hud-step-ask-test.sh                 # the install step against a stand-in for Wireless AutoPlay (no car files needed)

Test zips stay in `dist/` (never `dist/release`, never the public repo).
