import {
  RAZORPAY_CHECKOUT_URL,
  buildRazorpayCheckoutOptions,
  type PaymentRecord,
  type RazorpayCheckoutFailedPayload,
  type RazorpayCheckoutOptions,
  type RazorpayCheckoutSuccessPayload,
} from '../types/payment'

type RazorpayInstance = {
  open: () => void
  on: (
    event: 'payment.failed',
    handler: (payload: RazorpayCheckoutFailedPayload) => void,
  ) => void
}

type RazorpayConstructor = new (options: RazorpayCheckoutOptions) => RazorpayInstance

declare global {
  interface Window {
    Razorpay?: RazorpayConstructor
  }
}

let inFlightScriptPromise: Promise<RazorpayConstructor> | null = null
let activeCheckoutInstance = false

export function isCheckoutOpen(): boolean {
  return activeCheckoutInstance
}

export function resetCheckoutLock(): void {
  activeCheckoutInstance = false
}

export async function loadRazorpayCheckoutScript(timeoutMs = 15000): Promise<RazorpayConstructor> {
  if (typeof window === 'undefined' || typeof document === 'undefined') {
    throw new Error('Razorpay Checkout requires a browser environment.')
  }
  if (window.Razorpay) {
    return window.Razorpay
  }
  if (inFlightScriptPromise) {
    return inFlightScriptPromise
  }

  inFlightScriptPromise = new Promise<RazorpayConstructor>((resolve, reject) => {
    const existing = Array.from(document.scripts).find(
      script => script.src === RAZORPAY_CHECKOUT_URL,
    )
    const script = existing ?? document.createElement('script')
    let settled = false

    const cleanup = () => {
      window.clearTimeout(timerId)
      script.removeEventListener('load', onLoad)
      script.removeEventListener('error', onError)
    }

    const fail = (message: string) => {
      if (settled) return
      settled = true
      cleanup()
      inFlightScriptPromise = null
      reject(new Error(message))
    }

    const onLoad = () => {
      if (settled) return
      settled = true
      cleanup()
      if (window.Razorpay) {
        resolve(window.Razorpay)
      } else {
        inFlightScriptPromise = null
        reject(new Error('Razorpay Checkout script loaded without exposing window.Razorpay.'))
      }
    }

    const onError = () => {
      if (!existing && script.parentNode) {
        script.parentNode.removeChild(script)
      }
      fail('Could not load official Razorpay Checkout script. Check network access and try again.')
    }

    const timerId = window.setTimeout(() => {
      fail('Timed out waiting for official Razorpay Checkout script to load.')
    }, timeoutMs)

    script.addEventListener('load', onLoad)
    script.addEventListener('error', onError)

    if (!existing) {
      script.src = RAZORPAY_CHECKOUT_URL
      script.async = true
      document.head.appendChild(script)
    } else if (window.Razorpay) {
      onLoad()
    }
  })

  return inFlightScriptPromise
}

export async function openRazorpayTestCheckout(
  record: PaymentRecord,
  handlers: {
    onSuccess: (payload: RazorpayCheckoutSuccessPayload) => void
    onFailed: (payload: RazorpayCheckoutFailedPayload) => void
    onDismiss: () => void
  },
): Promise<void> {
  if (activeCheckoutInstance) {
    throw new Error('A Razorpay Checkout window is already active.')
  }

  activeCheckoutInstance = true
  try {
    const RazorpayCtor = await loadRazorpayCheckoutScript()
    let settledOrClosed = false

    const closeOnce = () => {
      if (settledOrClosed) return false
      settledOrClosed = true
      activeCheckoutInstance = false
      return true
    }

    const options = buildRazorpayCheckoutOptions(record, {
      onSuccess: payload => {
        if (!closeOnce()) return
        handlers.onSuccess(payload)
      },
      onDismiss: () => {
        if (!closeOnce()) return
        handlers.onDismiss()
      },
    })

    const rzp = new RazorpayCtor(options)
    rzp.on('payment.failed', payload => {
      // Razorpay Standard Checkout keeps its modal open for an alternate method until dismissed or succeeded.
      handlers.onFailed(payload)
    })
    rzp.open()
  } catch (failure) {
    activeCheckoutInstance = false
    throw failure
  }
}
