import type { Label, LabelType } from '../types/profile'

type LabelListProps = {
    codes: string[]
    byCode: Map<string, Label>
    type?: LabelType // pokaż tylko etykiety danego typu
    limit?: number // ile chipów pokazać, reszta jako „+N”
    emptyText?: string
}

const CHIP_CLASS: Record<LabelType, string> = {
    INTEREST: 'ui-chip',
    NEED: 'ui-chip need',
    PREFERENCE: 'ui-chip pref',
}

// Wyświetla etykiety jako chipy z nazwą ze słownika (nigdy z kodem technicznym)
function LabelList({ codes, byCode, type, limit, emptyText }: LabelListProps) {
    const labels = codes
        .map((code) => byCode.get(code))
        .filter((label): label is Label => label !== undefined && (!type || label.type === type))

    if (labels.length === 0) {
        return emptyText ? <p className="ui-muted">{emptyText}</p> : null
    }

    const visible = limit ? labels.slice(0, limit) : labels
    const hiddenCount = labels.length - visible.length

    return (
        <div className="ui-chips">
            {visible.map((label) => (
                <span key={label.code} className={CHIP_CLASS[label.type]}>
                    {label.name}
                </span>
            ))}
            {hiddenCount > 0 && <span className="ui-chip pref">+{hiddenCount}</span>}
        </div>
    )
}

export default LabelList
