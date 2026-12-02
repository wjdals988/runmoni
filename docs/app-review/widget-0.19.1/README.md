# 런모니 위젯 디자인 비교

0.19.1에서 홈 화면 러닝 위젯의 대기, 러닝 중, 일시정지 화면과 선택기 미리보기를 다시 디자인했다. 기존 위젯은 흰 면 위에 상태와 수치가 비슷한 굵기로 놓이고, 선택기에는 러너 아이콘만 보였다. 달리는 중 잠깐 내려다볼 때 경과 시간과 다음 조작이 먼저 읽히도록 순서와 크기를 바꿨다.

| 참고한 제품·지침 | 런모니에 적용한 결정 |
| --- | --- |
| Strava는 iPhone 위젯의 핵심 수치로 주간 거리를 보여준다. [Strava 위젯](https://support.strava.com/en-us/articles/15402018-ios-widget) | 러닝을 조작하는 작은 위젯에는 현재 세션의 경과 시간을 가장 굵게 표시한다. |
| Gentler Streak은 작은 위젯에서 그림과 짧은 상태 메시지를 짝짓고, Go Gentler에서는 운동 시작 버튼을 제공한다. [Gentler Streak 위젯](https://docs.gentler.app/using-gentler-streak-widgets/overview-of-available-gentler-streak-widgets) | 대기 중에는 트랙과 시작 조작을 묶는다. 기록 중 표시와 일시정지 표시를 각각 원형 마크와 두 줄 마크로 구분하고 텍스트를 함께 읽을 수 있게 했다. |
| Android는 위젯이 커질 때 정보를 단계적으로 늘리고 조작에 48dp 공간을 확보하는 방식을 제시한다. [Android 위젯 배치](https://developer.android.com/design/ui/mobile/guides/widgets/layouts) | 좁으면 시간과 주 조작, 넓으면 시간·거리와 일시정지·종료를 배치한다. 공간이 부족할 때도 적절한 조작이 남도록 실제 호스트 크기로 측정한다. |

밝은 바탕은 연한 블루, 다크 모드는 잉크 블루다. 트랙의 산호색 구간은 장식이고 진행률을 나타내지 않는다. 대기 화면에 거리나 시간 예시를 넣지 않았다. 기기에 따라 준비가 더 필요하면 시작 버튼 대신 ‘앱에서 준비’를 표시한다.
