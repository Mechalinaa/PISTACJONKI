import { CircleAlert, RefreshCw } from 'lucide-react'

import { describeApiError } from '../services/apiErrors'
import { useTranslation } from 'react-i18next'
import './ui.css'

// Stan „ładowanie…”
export function LoadingBox({ text }: { text: string }) {
    return (
        <div className="ui-loading" role="status">
            <span className="ui-spinner" />
            {text}
        </div>
    )
}

// Stan błędu z czytelnym komunikatem i przyciskiem „Spróbuj ponownie”
export function ErrorBox({ error, onRetry }: { error: unknown; onRetry?: () => void }) {
    const { t } = useTranslation()
    return (
        <div className="ui-alert error" role="alert">
            <CircleAlert size={17} />
            <div>
                {describeApiError(error)}
                {onRetry && (
                    <>
                        <br />
                        <button type="button" className="text-button" onClick={onRetry}>
                            <RefreshCw size={13} /> {t('common.retry')}
                        </button>
                    </>
                )}
            </div>
        </div>
    )
}
