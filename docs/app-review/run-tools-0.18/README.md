# 런모니 0.18 러닝 종료·기록·공유 검토

러너가 기록을 마치고, 어느 지점에서 몇 분이 걸렸는지 보고, 같은 유형의 운동을 다시 찾거나 이미지를 공유하는 흐름을 검토했다. 출발 전 날씨, 야외 집중, 탐색 위치 동의와 옷장의 피팅은 기존 Android 캡처 및 화면 구조와 대조했다. [0.17 기준 화면](../runner-training-0.17/README.md) · [홈과 코스 비교](../interface-polish-0.16/README.md) · [로그인·옷장·공유](../2026-11-29-five-design-review/README.md)

| Before | After | 러너에게 달라지는 점 |
| --- | --- | --- |
| 종료 확인에 거리와 시간이 한 줄로 표시되고 확인하는 동안의 기록 상태를 알기 어려웠다. | 거리와 러닝 시간을 분리하고, 기록 중·수동 또는 자동 일시정지·복구 상태에 맞는 문구를 보여 준다. | 실제 기록이 계속되는지 확인하고 취소하거나 ‘저장하고 마치기’를 누른다. |
| 1km 표에서 특정 거리까지의 시간을 보려면 각 구간을 직접 더해야 했다. | 페이스와 누적 러닝 시간을 같은 행에서 읽는다. 선택한 구간 카드에도 통과 시간을 표시한다. | 5km, 10km 등 실제로 통과한 지점에서의 시간을 확인한다. 앞선 측정이 누락되면 이후 페이스는 남기고 누적 시간은 ‘—’로 표시한다. |
| 같은 기간의 목표·인터벌·일반 러닝이 한 목록에 섞였다. | 프로필의 ‘전체·목표·인터벌’ 선택을 기록 목록과 거리·시간·횟수 합계, 기록일 선택에 함께 적용한다. | 과거 훈련을 찾고 결과에서 돌아와도 선택한 유형과 기간을 유지한다. 두 훈련을 함께 설정한 기록은 두 필터에 모두 나온다. |
| 공유 이미지에 내 경로 모양을 넣을 수 없고 날짜·이름 선택은 편집 도구 안에 있었다. | 이미지에 포함할 정보를 한곳에서 고른다. 경로 윤곽은 사용자가 켠 초안에서만 그린다. | 미리보기에서 공유 범위를 확인한다. 경로 자체로 장소를 짐작할 수 있다는 점도 선택하는 자리에 안내한다. |

## 다섯 스킬의 적용

| 스킬 | 반영한 판단 |
| --- | --- |
| frontend-design | 결과표에서는 거리·페이스·누적 시간을 고정폭 숫자로 맞추고 누적 시간에 앱의 경로 블루를 썼다. 종료 화면에서는 거리와 시간을 같은 면에, 저장과 취소를 손이 닿는 다음 줄에 놓았다. |
| UI UX Pro Max | Compose 레이아웃과 선택 조작 지침을 적용했다. 넓은 표의 숫자 열은 오른쪽으로 정렬하고, 열 너비가 부족하면 항목 이름과 값을 세로로 배치한다. 훈련 필터와 종료 행동의 최소 터치 영역은 48dp다. |
| Hallmark | 기록이 없는 지점에는 추정치를 채우지 않는다. 공유 카드의 그래픽에는 실제 러닝에서 측정된 경로 형태를 사용하고 신호가 끊긴 구간은 띄운다. |
| Emil Design Engineering | 훈련 유형 선택의 표면색은 120ms 동안 바뀐다. 체크 표시는 즉시 바뀌며 자리를 미리 확보해 옆 선택지가 밀리지 않는다. 동작 줄이기와 절전 설정을 반영하고 실시간 수치는 바로 갱신한다. |
| Web Design Guidelines | 선택 상태를 색과 체크, 라디오 역할로 표현한다. 결과표 행에는 구간·페이스·누적 러닝 시간을 포함한 읽기 이름을 제공한다. 화면의 진행 안내와 비동기 이미지가 같은 편집 상태를 가리키게 했다. |

[UI UX Pro Max](https://github.com/nextlevelbuilder/ui-ux-pro-max-skill/tree/11ca2b3bdd555649f278ee348c32a9302b24dcf1) · [Hallmark](https://github.com/Nutlope/hallmark/tree/04977e15f3dfd6ee4b74c887dac3eb52665d6c92/skills/hallmark) · [Emil Design Engineering](https://github.com/emilkowalski/skills/blob/64eb3deb9a5fbfa041faf783e0bc3fd635872e9c/skills/emil-design-eng/SKILL.md) · [Web Design Guidelines](https://github.com/vercel-labs/web-interface-guidelines/blob/434b7f91364665f2f733b310ec54809bf8f37937/command.md)

## 비교한 러닝 앱

Strava는 활동을 이미지로 공유할 때 지도와 사진을 고를 수 있고, Garmin Connect는 활동 상세에서 랩·인터벌을 확인하는 동선을 제공한다. 런모니는 사진·미니미·기록을 꾸미는 편집기에 경로 윤곽을 선택 사항으로 넣고, 기존 구간표에 일시정지를 제외한 누적 시간을 더했다. [Strava 공유 안내](https://support.strava.com/en-us/articles/15401840-sharing-your-strava-activities) · [Garmin Connect 구간 안내](https://support.garmin.com/en-GB/?faq=NiyNdddfq4118YjC9JKVj9)
