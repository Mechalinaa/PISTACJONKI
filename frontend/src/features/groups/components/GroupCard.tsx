import { ChevronRight, Crown, Users } from 'lucide-react'

import { formatDate } from '../../../utils/format'
import type { GroupSummary } from '../types/group'
import { useTranslation } from 'react-i18next'

type GroupCardProps = {
    group: GroupSummary
    onOpen: () => void
}

// Karta grupy na liście „Moje grupy”
function GroupCard({ group, onOpen }: GroupCardProps) {
    const { t } = useTranslation()
    const isOwner = group.myRole === 'OWNER'

    return (
        <button type="button" className="group-card" onClick={onOpen}>
            <div className="group-card-icon">
                <Users size={21} />
            </div>

            <div className="group-card-body">
                <h3>{group.name}</h3>
                <div className="group-card-meta">
                    <span className={`ui-badge ${isOwner ? 'solid' : 'green'}`}>
                        {isOwner && <Crown size={11} />}
                        {isOwner ? t('groups.owner') : t('groups.member')}
                    </span>
                    <span>
                        {t('groups.people', { count: group.memberCount })}
                    </span>
                    <span>· od {formatDate(group.createdAt)}</span>
                </div>
            </div>

            <ChevronRight size={18} className="group-card-arrow" />
        </button>
    )
}

export default GroupCard
