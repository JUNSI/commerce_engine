import React, { useMemo, useState } from 'react'
import SelectBase, { type SelectOptionItem } from './SelectBase'

interface NativeSelectProps extends Omit<React.SelectHTMLAttributes<HTMLSelectElement>, 'onChange' | 'value' | 'defaultValue' | 'size'> {
  value?: string | number | ReadonlyArray<string>
  defaultValue?: string | number | ReadonlyArray<string>
  onChange?: React.ChangeEventHandler<HTMLSelectElement>
  variant?: 'default' | 'sidebar'
  children?: React.ReactNode
}

interface ParsedOption {
  value: string
  label: string
  disabled?: boolean
  raw: React.ReactNode
}

function collectOptions(children: React.ReactNode, out: ParsedOption[]) {
  React.Children.forEach(children, (child) => {
    if (child === null || child === undefined || typeof child === 'boolean') return
    if (Array.isArray(child)) {
      collectOptions(child, out)
      return
    }
    if (!React.isValidElement(child)) return
    if (child.type === React.Fragment) {
      collectOptions((child.props as any).children, out)
      return
    }
    if (child.type === 'option') {
      const props = child.props as any
      const value = props.value !== undefined ? String(props.value) : String(props.children ?? '')
      const labelNode = props.children
      const label = typeof labelNode === 'string' || typeof labelNode === 'number'
        ? String(labelNode)
        : React.Children.toArray(labelNode).map((part) => typeof part === 'string' || typeof part === 'number' ? String(part) : '').join('') || value
      out.push({ value, label, disabled: Boolean(props.disabled), raw: child })
      return
    }
    if (child.type === 'optgroup') {
      collectOptions((child.props as any).children, out)
    }
  })
}

/** Dropdown replacement for native <select> JSX; preserves the native select proxy and event-style onChange. */
export default function NativeSelect({
  children,
  value,
  defaultValue,
  onChange,
  variant = 'default',
  className,
  disabled,
  id,
  name,
  required,
  title,
  ...rest
}: NativeSelectProps) {
  const parsed = useMemo(() => {
    const out: ParsedOption[] = []
    collectOptions(children, out)
    return out
  }, [children])

  const initialValue = useMemo(() => {
    if (value !== undefined) return String(Array.isArray(value) ? value[0] ?? '' : value)
    if (defaultValue !== undefined) return String(Array.isArray(defaultValue) ? defaultValue[0] ?? '' : defaultValue)
    return parsed[0]?.value ?? ''
  }, [value, defaultValue, parsed])
  const [internalValue, setInternalValue] = useState(initialValue)
  const controlled = value !== undefined
  const currentValue = controlled ? String(Array.isArray(value) ? value[0] ?? '' : value) : internalValue

  const options: SelectOptionItem[] = parsed.map((option) => ({
    value: option.value,
    label: option.label,
    disabled: option.disabled,
  }))

  const handleChange = (nextValue: string) => {
    if (!controlled) setInternalValue(nextValue)
    onChange?.({ target: { value: nextValue }, currentTarget: { value: nextValue } } as unknown as React.ChangeEvent<HTMLSelectElement>)
  }

  const ariaLabel = (rest as any)['aria-label'] as string | undefined
  const ariaDescribedBy = (rest as any)['aria-describedby'] as string | undefined

  return (
    <SelectBase
      id={id}
      name={name}
      required={required}
      disabled={disabled}
      title={title}
      value={currentValue}
      onChange={handleChange}
      options={options}
      ariaLabel={ariaLabel || title}
      ariaDescribedBy={ariaDescribedBy}
      className={className}
      variant={variant}
      nativeChildren={children}
      nativeProps={rest as Record<string, unknown>}
    />
  )
}
