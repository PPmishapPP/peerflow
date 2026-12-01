import { forwardRef } from 'react';
import type { ButtonHTMLAttributes, InputHTMLAttributes, ReactNode, TextareaHTMLAttributes } from 'react';
import { initials } from '../format';

/**
 * Базовые элементы интерфейса.
 *
 * <p>Всё — нативные `button`/`input`/`select` и `label`, поэтому клавиатура,
 * экранный диктор и мобильная клавиатура работают без отдельных обработчиков
 * (`BR-WEB-2`). Стили заданы классами из `app/index.css`.
 */

type ButtonVariant = 'primary' | 'ghost' | 'danger' | 'plain';

export interface ButtonProps extends ButtonHTMLAttributes<HTMLButtonElement> {
  variant?: ButtonVariant;
  small?: boolean;
  block?: boolean;
}

export function Button({
  variant = 'plain',
  small = false,
  block = false,
  className = '',
  type = 'button',
  ...rest
}: ButtonProps) {
  const classes = [
    'btn',
    variant === 'plain' ? '' : `btn-${variant}`,
    small ? 'btn-sm' : '',
    block ? 'btn-block' : '',
    className,
  ]
    .filter(Boolean)
    .join(' ');
  return <button type={type} className={classes} {...rest} />;
}

export interface FieldProps {
  /** Идентификатор поля: связывает подпись, подсказку и ошибку с элементом. */
  id: string;
  label: string;
  hint?: string;
  error?: string;
  children: (props: { id: string; describedBy?: string }) => ReactNode;
}

export function Field({ id, label, hint, error, children }: FieldProps) {
  const describedBy = error ? `${id}-error` : hint ? `${id}-hint` : undefined;
  return (
    <div className="field">
      <label className="field-label" htmlFor={id}>
        {label}
      </label>
      {children({ id, describedBy })}
      {hint && !error && (
        <span className="field-hint" id={`${id}-hint`}>
          {hint}
        </span>
      )}
      {error && (
        <span className="field-hint" id={`${id}-error`} role="alert">
          {error}
        </span>
      )}
    </div>
  );
}

/**
 * Поля пропускают `ref` к нативному элементу: формы используют
 * `react-hook-form`, а он читает значение из самого `input`, а не из
 * состояния React.
 */
export const TextInput = forwardRef<
  HTMLInputElement,
  InputHTMLAttributes<HTMLInputElement> & { invalid?: boolean }
>(function TextInput({ invalid = false, className = '', ...rest }, ref) {
  return (
    <input
      ref={ref}
      className={`input ${className}`.trim()}
      aria-invalid={invalid ? 'true' : undefined}
      {...rest}
    />
  );
});

export const TextArea = forwardRef<
  HTMLTextAreaElement,
  TextareaHTMLAttributes<HTMLTextAreaElement> & { invalid?: boolean }
>(function TextArea({ invalid = false, className = '', ...rest }, ref) {
  return (
    <textarea
      ref={ref}
      className={`textarea ${className}`.trim()}
      aria-invalid={invalid ? 'true' : undefined}
      {...rest}
    />
  );
});

export function Alert({
  children,
  tone = 'info',
}: {
  children: ReactNode;
  tone?: 'info' | 'error' | 'warning';
}) {
  return (
    <div className={`alert alert-${tone}`} role={tone === 'error' ? 'alert' : 'status'}>
      {children}
    </div>
  );
}

export function Avatar({ name, small = false }: { name: string; small?: boolean }) {
  return (
    <span className={`avatar ${small ? 'avatar-sm' : ''}`.trim()} aria-hidden="true">
      {initials(name) || '?'}
    </span>
  );
}

export function Skeleton({ count = 3 }: { count?: number }) {
  return (
    <div className="list" aria-hidden="true">
      {Array.from({ length: count }, (_, index) => (
        <div className="skeleton" key={index} />
      ))}
    </div>
  );
}

/** Ошибка запроса с кнопкой «повторить». */
export function ErrorState({ message, onRetry }: { message: string; onRetry?: () => void }) {
  return (
    <div className="stack">
      <Alert tone="error">{message}</Alert>
      {onRetry && (
        <div>
          <Button variant="ghost" onClick={onRetry}>
            Повторить
          </Button>
        </div>
      )}
    </div>
  );
}

export function EmptyState({ children }: { children: ReactNode }) {
  return (
    <div className="card muted" role="status">
      {children}
    </div>
  );
}

export function Chip({
  active,
  children,
  ...rest
}: ButtonHTMLAttributes<HTMLButtonElement> & { active: boolean }) {
  return (
    <button type="button" className="chip" aria-pressed={active} {...rest}>
      {children}
    </button>
  );
}
