import { Check, CheckCheck } from 'lucide-react'
import type { Range } from '../contacts/workspace'

export function acknowledged(seq: string, range: Range | null) {
  return !!range && BigInt(seq) >= BigInt(range.firstOwnSeq) && BigInt(seq) <= BigInt(range.lastOwnSeq)
}

export function MessageStatus({seq,range}: {seq:string;range:Range|null}) {
  return acknowledged(seq,range)
    ? <span className="read"><CheckCheck size={14}/>已读</span>
    : <span><Check size={13}/>已发送</span>
}
