import { router } from 'expo-router';
import {
  ChevronRight,
  CloudDownload,
  House,
  LogIn,
  Map as MapIcon,
  PencilRuler,
  Ruler,
  Send,
  Smartphone,
  TriangleAlert,
  type LucideIcon,
} from 'lucide-react-native';
import { useState } from 'react';
import { Pressable, StyleSheet, View } from 'react-native';

import { AppText } from '@/components/common/AppText';
import { BottomSheet } from '@/components/common/BottomSheet';
import { Card } from '@/components/common/Card';
import { PrimaryButton } from '@/components/common/PrimaryButton';
import { ScreenContainer } from '@/components/common/ScreenContainer';
import { SecondaryButton } from '@/components/common/SecondaryButton';
import { StatusChip } from '@/components/common/StatusChip';
import { TopBar } from '@/components/common/TopBar';
import { Colors, Radius, Spacing } from '@/constants/theme';
import { fetchRooms } from '@/services/api/endpoints';
import { roomSizeLabel } from '@/services/space/geometry';
import { useAuth } from '@/store/AuthProvider';
import { useGarden } from '@/store/GardenProvider';
import type { ApiRoom } from '@/types/api';

interface Step {
  icon: LucideIcon;
  title: string;
  description: string;
}

const STEPS: Step[] = [
  {
    icon: Smartphone,
    title: 'ARCore 측정 앱 열기',
    description: '안드로이드 폰에서 방 측정 앱을 열어요.',
  },
  {
    icon: Ruler,
    title: '방 모서리와 창문 측정',
    description: '바닥 모서리를 차례로 찍고, 창문은 네 꼭짓점을 찍어요.',
  },
  {
    icon: Send,
    title: "'저장한 방 서버 전송'",
    description: '서버 주소와 LUMAP 계정(이메일·비밀번호)을 넣고 보내요.',
  },
  {
    icon: CloudDownload,
    title: '여기서 방 불러오기',
    description: '같은 계정으로 로그인한 뒤 아래 버튼을 눌러요.',
  },
];

/**
 * 공간 측정 안내.
 * 방 측정은 별도 ARCore 앱(안드로이드)이 하고 서버에 올린다(POST /rooms/import-ar).
 * 이 화면은 그 순서를 안내하고, 서버에 올라간 방을 불러온다(GET /rooms).
 * 서버에 방이 여러 개면 불러올 방을 고른다 (최근 방부터). 목록에는 이름·바닥 면적만 보여 준다.
 */
export default function RoomScanScreen() {
  const { state, actions } = useGarden();
  const auth = useAuth();
  const { room, sync } = state;
  const signedIn = auth.status === 'signedIn';
  const [listing, setListing] = useState(false);
  const [choices, setChoices] = useState<ApiRoom[]>([]);
  const [picking, setPicking] = useState(false);
  const loading = sync.status === 'loading' || listing;

  const openRoomPicker = async () => {
    setListing(true);
    try {
      const rooms = [...(await fetchRooms())].sort((a, b) => b.id - a.id);
      if (rooms.length >= 2) {
        setChoices(rooms);
        setPicking(true);
      } else if (rooms.length === 1) {
        await actions.loadServerRoom(rooms[0].id, true);
      } else {
        await actions.reloadFromServer();
      }
    } catch {
      // 목록을 못 받으면 예전처럼 동기화만 한다 (오류는 아래 '지금 앱의 방' 카드에 나온다)
      await actions.reloadFromServer();
    } finally {
      setListing(false);
    }
  };

  const pickRoom = (index: number) => {
    const picked = choices[index];
    setPicking(false);
    if (picked) void actions.loadServerRoom(picked.id, index === 0);
  };

  const footer = signedIn ? (
    <>
      <PrimaryButton
        title={loading ? '불러오는 중…' : '서버에서 방 불러오기'}
        icon={CloudDownload}
        disabled={loading}
        onPress={openRoomPicker}
      />
      {room.server ? (
        <SecondaryButton title="내 공간 보기" icon={MapIcon} variant="ghost" size="md" onPress={() => router.navigate('/space')} />
      ) : null}
    </>
  ) : (
    <PrimaryButton title="로그인하고 방 불러오기" icon={LogIn} onPress={() => router.push('/login')} />
  );

  return (
    <ScreenContainer header={<TopBar title="공간 측정" />} footer={footer}>
      <AppText variant="label" color={Colors.primary} style={styles.eyebrow}>
        Room measurement
      </AppText>
      <AppText variant="title" style={styles.title}>
        방 측정은 ARCore 앱에서 해요
      </AppText>
      <AppText variant="body" color={Colors.textSecondary} style={styles.subtitle}>
        측정한 방을 서버로 보내면, LUMAP이 그 방을 불러와 빛 지도를 만들어요.
      </AppText>

      <Card padding={Spacing.xl} radius={Radius.xl} style={styles.section}>
        {STEPS.map((s, i) => (
          <View key={s.title} style={[styles.step, i < STEPS.length - 1 && styles.stepGap]}>
            <View style={styles.stepNo}>
              <AppText variant="captionStrong" color={Colors.white}>
                {`${i + 1}`}
              </AppText>
            </View>
            <View style={styles.flex}>
              <View style={styles.stepTitle}>
                <s.icon size={15} color={Colors.primary} strokeWidth={1.9} />
                <AppText variant="bodyStrong">{s.title}</AppText>
              </View>
              <AppText variant="caption" color={Colors.textSecondary}>
                {s.description}
              </AppText>
            </View>
          </View>
        ))}
      </Card>

      {/* 지금 앱에 있는 방 */}
      <Card tone={room.server ? 'green' : 'muted'} bordered={!room.server} shadow={false} padding={Spacing.lg} radius={Radius.lg} style={styles.section}>
        <View style={styles.roomRow}>
          <View style={styles.flex}>
            <AppText variant="captionStrong" color={Colors.textSecondary}>
              지금 앱의 방
            </AppText>
            <AppText variant="h3">{room.name}</AppText>
            <AppText variant="caption" color={Colors.textSecondary}>
              {roomSizeLabel(room)} · 창문 {room.windows.length}개
            </AppText>
          </View>
          <StatusChip label={room.server ? '서버 방' : '예시 방'} tone={room.server ? 'green' : 'neutral'} size="sm" />
        </View>
        <AppText variant="small" color={sync.status === 'error' ? Colors.clayDeep : Colors.textSecondary} style={styles.syncText}>
          {syncText(signedIn, sync.status, sync.message, !!room.server)}
        </AppText>
      </Card>

      {/* ARCore를 쓸 수 없는 폰(아이폰 등)은 줄자로 잰 값으로 직접 입력 */}
      <Card padding={Spacing.lg} radius={Radius.lg} style={styles.section}>
        <View style={styles.manualRow}>
          <Ruler size={18} color={Colors.primary} strokeWidth={1.9} />
          <View style={styles.flex}>
            <AppText variant="bodyStrong">ARCore를 쓸 수 없나요?</AppText>
            <AppText variant="caption" color={Colors.textSecondary}>
              줄자로 잰 방 크기와 창문 위치로 직접 입력할 수 있어요. 직사각형·ㄱ자 방을 지원해요.
            </AppText>
          </View>
        </View>
        <SecondaryButton
          title="직접 입력하기"
          icon={PencilRuler}
          variant="outline"
          size="md"
          onPress={() => router.push(signedIn ? '/room-new' : '/login')}
          style={styles.manualButton}
        />
      </Card>

      <View style={[styles.section, styles.note]}>
        <TriangleAlert size={15} color={Colors.textTertiary} strokeWidth={1.9} />
        <AppText variant="small" color={Colors.textTertiary} style={styles.flex}>
          ARCore 측정은 안드로이드만 지원해요. 측정 앱의 서버 주소는 LUMAP과 같은 서버로 넣어 주세요.
        </AppText>
      </View>

      <BottomSheet visible={picking} onClose={() => setPicking(false)} title="불러올 방 선택">
        {choices.map((r, i) => (
          <Pressable
            key={r.id}
            accessibilityRole="button"
            accessibilityLabel={`${r.name} 불러오기`}
            onPress={() => pickRoom(i)}
            style={({ pressed }) => [styles.choice, i > 0 && styles.choiceDivider, pressed && styles.choicePressed]}>
            <View style={styles.choiceIcon}>
              <House size={17} color={Colors.primary} strokeWidth={1.9} />
            </View>
            <View style={styles.flex}>
              <AppText variant="bodyStrong" numberOfLines={1}>
                {r.name}
              </AppText>
              <AppText variant="caption" color={Colors.textSecondary}>
                {`바닥 ${r.floorAreaM2.toFixed(1)}㎡`}
              </AppText>
            </View>
            <ChevronRight size={18} color={Colors.textTertiary} strokeWidth={1.9} />
          </Pressable>
        ))}
      </BottomSheet>
    </ScreenContainer>
  );
}

function syncText(signedIn: boolean, status: string, message: string | null, hasServerRoom: boolean): string {
  if (!signedIn) return '로그인 전이라 예시 방을 보여주고 있어요.';
  if (status === 'loading') return '서버에서 방을 불러오는 중이에요…';
  if (status === 'error') return `불러오지 못했어요 · ${message ?? '알 수 없는 오류'}`;
  if (!hasServerRoom) return '서버에 측정한 방이 아직 없어요. ARCore 앱에서 먼저 보내 주세요.';
  return '서버에 저장된 방을 쓰고 있어요.';
}

const styles = StyleSheet.create({
  flex: { flex: 1 },
  eyebrow: {
    marginTop: Spacing.sm,
  },
  title: {
    marginTop: Spacing.sm,
  },
  subtitle: {
    marginTop: Spacing.sm,
  },
  section: {
    marginTop: Spacing.xl,
  },
  step: {
    flexDirection: 'row',
    gap: Spacing.md,
  },
  stepGap: {
    marginBottom: Spacing.lg,
  },
  stepNo: {
    width: 26,
    height: 26,
    borderRadius: 13,
    backgroundColor: Colors.primary,
    alignItems: 'center',
    justifyContent: 'center',
  },
  stepTitle: {
    flexDirection: 'row',
    alignItems: 'center',
    gap: 6,
    marginBottom: 2,
  },
  roomRow: {
    flexDirection: 'row',
    alignItems: 'flex-start',
    gap: Spacing.md,
  },
  syncText: {
    marginTop: Spacing.sm,
  },
  note: {
    flexDirection: 'row',
    alignItems: 'flex-start',
    gap: Spacing.sm,
    paddingHorizontal: Spacing.xs,
  },
  manualRow: {
    flexDirection: 'row',
    alignItems: 'flex-start',
    gap: Spacing.md,
  },
  manualButton: {
    marginTop: Spacing.md,
  },
  choice: {
    flexDirection: 'row',
    alignItems: 'center',
    gap: Spacing.md,
    paddingVertical: Spacing.md,
  },
  choiceDivider: {
    borderTopWidth: StyleSheet.hairlineWidth,
    borderTopColor: Colors.divider,
  },
  choicePressed: {
    opacity: 0.6,
  },
  choiceIcon: {
    width: 34,
    height: 34,
    borderRadius: 17,
    backgroundColor: Colors.lightGreen,
    alignItems: 'center',
    justifyContent: 'center',
  },
});
