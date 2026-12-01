import { useState } from 'react'

import CategoryIcon from './CategoryIcon'

type EventImageProps = {
    imageUrl: string | null
    category: string
    className?: string
}

// Zdjęcie wydarzenia. Gdy go nie ma (null) albo się nie wczyta – estetyczny placeholder.
function EventImage({ imageUrl, category, className = '' }: EventImageProps) {
    const [failed, setFailed] = useState(false)

    if (imageUrl === null || failed) {
        return (
            <div className={`discover-image-placeholder ${className}`} aria-hidden="true">
                <CategoryIcon category={category} size={34} strokeWidth={1.4} />
            </div>
        )
    }

    return (
        <img
            className={className}
            src={imageUrl}
            alt=""
            loading="lazy"
            onError={() => setFailed(true)}
        />
    )
}

export default EventImage
