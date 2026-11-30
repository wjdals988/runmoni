# 런모니 러닝 기록과 훈련 화면 검토

0.16에서 러너가 출발 전에 최근 훈련량을 확인하고, 달리는 중 목표를 읽고, 돌아와 구간과 과거 기록을 찾는 흐름을 점검했다. [0.16 화면](../interface-polish-0.16/README.md)

| 이전 흐름에서 발견한 문제 | 0.17에서 반영한 기능 |
| --- | --- |
| 홈의 날짜별 표시만으로 하루의 운동량과 시간을 함께 읽기 어려웠다. | 최근 7일의 총거리 막대를 같은 0 기준선에서 비교한다. 날짜를 누르면 그날의 거리·횟수·활동 시간을 읽는다. |
| 출발할 때 설정한 목표가 야외 집중 화면에서 사라졌다. | 거리 중심 화면에 목표까지 남은 거리 또는 활동 시간을 표시한다. 인터벌 중에는 현재 단계와 남은 시간이 먼저 보인다. |
| 결과 표에서 빠른 구간과 느린 구간을 찾으려면 페이지를 넘겨야 했다. | 측정된 1km 구간의 페이스 차이를 표시하고 양 끝 구간을 바로 선택한다. 기록된 구간 수와 완료한 구간 수를 함께 보여 준다. |
| 과거 기록이 드문 달을 찾으려면 이전 기간을 반복해서 눌러야 했다. | 프로필의 ‘기록일 선택’에서 실제 러닝이 있는 날짜와 횟수를 보고 일별 기록을 연다. ‘오늘로’, ‘이번 달로’, ‘올해로’로 현재 기간에 돌아온다. |

탐색에서는 지도 제스처에 가려지는 내 위치 공유 해제를 확인했다. 이미 내 위치 공유를 켜 둔 사용자는 지도 앞에서 공개 상태를 확인하고 공유를 끌 수 있다. 크루의 당일 모임 재진입, 옷장의 피팅, 공유의 미리보기 준비·실패, 설정의 업데이트 안내도 기존 검토 화면과 구현을 대조했다.

구간 상세의 기준은 Strava의 러닝 활동 화면을 참고했다. 런모니에서는 기기에 기록된 완전한 1km 구간의 실제 초 단위 페이스를 사용하고, 구간이 빠진 러닝에는 비교에 포함한 수를 명시한다. [Strava 러닝 활동 화면](https://support.strava.com/en-us/articles/15401883-run-activity-pages)

## 다섯 디자인 기준의 적용

| 기준 | 이번 화면에 적용한 판단 |
| --- | --- |
| frontend-design | 주간 거리에는 날짜순으로 같은 색의 막대를 사용하고, 달리는 동안은 남은 목표를 현재 거리와 같은 축에 놓는다. |
| UI UX Pro Max | Compose·차트 지침을 조회해 날짜와 구간 조작에 48dp 이상을 확보하고 값의 크기를 수치로도 제공한다. 긴 날짜와 좁은 창은 내용을 재배치한다. |
| Hallmark | 기존 트랙 팔레트와 한글 서체를 사용한다. 측정한 값으로만 훈련량과 구간 차이를 그리며 빈 날짜와 누락된 측정을 구별한다. |
| Emil Design Engineering | 자주 바뀌는 러닝 숫자는 즉시 읽을 수 있게 하고 날짜 선택의 색 변화는 짧게 처리한다. 동작 줄이기에서 선택 상태는 즉시 바뀐다. |
| Web Design Guidelines | 날짜 조작의 선택 상태, 구간 버튼의 기능 이름, 읽기 순서, 반복 항목의 포커스와 키를 Android Compose에서 점검한다. |

[UI UX Pro Max](https://github.com/nextlevelbuilder/ui-ux-pro-max-skill/tree/11ca2b3bdd555649f278ee348c32a9302b24dcf1) · [Hallmark](https://github.com/Nutlope/hallmark/tree/04977e15f3dfd6ee4b74c887dac3eb52665d6c92/skills/hallmark) · [Emil Design Engineering](https://github.com/emilkowalski/skills/blob/64eb3deb9a5fbfa041faf783e0bc3fd635872e9c/skills/emil-design-eng/SKILL.md) · [Web Design Guidelines](https://github.com/vercel-labs/web-interface-guidelines/blob/434b7f91364665f2f733b310ec54809bf8f37937/command.md)
