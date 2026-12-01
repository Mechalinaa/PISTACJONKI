import { ChevronRight, Crown, Users } from 'lucide-react'

import { formatDate, pluralize } from '../../../utils/format'
import type { GroupSummary } from '../types/group'

type GroupCardProps = {
    group: GroupSummary
    onOpen: () => void
}

// Karta grupy na liście „Moje grupy”
function GroupCard({ group, onOpen }: GroupCardProps) {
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
                        {isOwner ? 'Właściciel' : 'Członek'}
                    </span>
                    <span>
                        {group.memberCount} {pluralize(group.memberCount, 'osoba', 'osoby', 'osób')}
                    </span>
                    <span>· od {formatDate(group.createdAt)}</span>
                </div>
            </div>

            <ChevronRight size={18} className="group-card-arrow" />
        </button>
    )
}

export default GroupCard
