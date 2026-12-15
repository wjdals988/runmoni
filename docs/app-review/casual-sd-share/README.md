# 공유 편집과 캐주얼 SD 미니미

비율과 스타일은 선택 전에도 각 결과의 모양을 볼 수 있게 했다. 가로로 쓸어 옆 값으로 이동하거나 원하는 값을 누르면 미리보기가 바뀐다. 날짜, 닉네임, 코스를 같은 화면에서 개별 선택한다. 코스 공개는 기본으로 꺼져 있으며 경로가 없는 경우 해당 항목을 비활성화한다.

## 다섯 가지 디자인 검토

| 기준 | 발견한 문제와 적용한 변경 |
| --- | --- |
| frontend-design | 세 종류의 글자 버튼이 같은 무게로 반복됐다. 실제 프레임 비율, 기록 배치 모양, 체크 상태를 각각 시각화했다. |
| [UI UX Pro Max](https://github.com/nextlevelbuilder/ui-ux-pro-max-skill/tree/11ca2b3bdd555649f278ee348c32a9302b24dcf1) | 직접 터치와 스와이프를 함께 지원한다. 항목마다 세로 48dp 이상을 확보하고 좁은 화면에서 제목을 위로 이동한다. |
| [Hallmark](https://github.com/Nutlope/hallmark/tree/04977e15f3dfd6ee4b74c887dac3eb52665d6c92/skills/hallmark) | [기존 앱 기준](../../../DESIGN.md)을 유지하고 세 줄의 시작점과 선택 항목 중심선을 맞췄다. 비율, 스타일, 포함 정보의 바깥 테두리를 없앴다. |
| [Emil Design Engineering](https://github.com/emilkowalski/skills/blob/64eb3deb9a5fbfa041faf783e0bc3fd635872e9c/skills/emil-design-eng/SKILL.md) | 옵션마다 화면을 전환하는 비용을 줄였다. 제스처를 마칠 때 한 번 적용하고 미리보기 생성 중에는 기존 결과를 유지한다. |
| [Web Design Guidelines](https://github.com/vercel-labs/web-interface-guidelines/blob/434b7f91364665f2f733b310ec54809bf8f37937/command.md) | 상단 눈 아이콘에 숨겨진 공개 범위를 드러냈다. Android 접근성 서비스에서 선택과 체크 상태를 구분하고 색 외에 밑줄과 체크 표시를 사용한다. |

## 미니미

[3번 캐주얼 SD 시안에 참고한 Pikatang](https://github.com/JadeYui07/pikatang-pixel-art-skill/tree/b6f8f31bd42781c208e29d03ceccd2d61285ed60)의 캐릭터 시트 지침을 활용했다. [Aseprite](https://github.com/aseprite/aseprite)의 프레임과 레이어 구성을 참고해 앱 코드에서 눈·볼·입·머리 하이라이트를 픽셀 배열로 그린다. 기존 256×384 셀의 각 포즈에 맞춰 머리와 몸 비율을 조정한다. 장착물이 바꾼 픽셀은 얼굴 장식보다 앞에 놓는다. 기존 원화와 장착 ID, 애니메이션 속도는 유지한다.

[이전 공유 화면](../share-tabs/share-photo-tabs.png) · [새 공유 화면](share-photo-tabs.png) · [포함 정보](share-route-options-390.png) · [남녀 기본형과 착용 샘플](casual-sd.png)

## 확인한 동작

- 디버그 앱과 테스트 APK 빌드, JVM 단위 테스트 324개 통과.
- Android 10 에뮬레이터에서 8개 검사를 실행했다. 남녀 정지·달리기와 옷 색상, 320dp 화면의 스와이프와 직접 선택, 초안 복원, 공개 정보 선택과 저장 PNG 일치, 영상 프레임을 확인했다.
- 모자챙 여백 조정 후 첫 프레임의 얼굴이 가로로 늘어나는 현상을 반복 실행으로 발견했다. 좌표 계산을 정수화하고 얼굴 영역과 양쪽 경계를 검사한다. 최종 빌드에서 관련 Android 검사 4개를 다시 통과했다.
- [코스와 닉네임이 있는 사진 편집기](share-route-enabled-390.png) · [완주 카드](video-card-5s-end.png) · [테스트 좌표의 드론뷰](video-course-10s-end.png)
- 테스트 기록과 예시 착장을 사용했다. 실기기, 모든 장비 조합, 실제 지도 다운로드와 MP4 인코딩은 이번 검증 범위에 포함되지 않았다.
- 수정 후 세 번 독립 실행한 캐릭터 시트의 SHA-256은 모두 `f989ded915c13b68c27a3b8b50d22e25feb31bb97ea5546718c7a23788d3c5d5`로 일치했다.
