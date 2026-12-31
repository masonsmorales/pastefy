<script lang="ts" setup>
import Dialog from 'primevue/dialog'
import InputText from 'primevue/inputtext'
import Password from 'primevue/password'
import Button from 'primevue/button'
import Divider from 'primevue/divider'
import Checkbox from 'primevue/checkbox'
import { useAppInfoStore } from '@/stores/app-info.ts'
import { computed, ref, watch } from 'vue'
import { useTranslation } from 'i18next-vue'
import { useCurrentUserStore } from '@/stores/current-user.ts'
import type { LoginModalMode } from '@/types/user.ts'

const currentUserStore = useCurrentUserStore()
const { t } = useTranslation()

const visible = defineModel<boolean>('visible')
const mode = defineModel<LoginModalMode>('mode', { default: 'login' })

const username = ref('')
const email = ref('')
const password = ref('')
const code = ref('')
// "Remember me" is off by default. It applies to the password form and to the provider buttons below it.
const remember = ref(false)
const appInfoStore = useAppInfoStore()
const rememberDays = computed(() => appInfoStore.appInfo?.remember_me_days || 30)
const oauthHref = (authType: string) =>
  `/api/v2/auth/oauth2/${authType}${remember.value ? '?remember=true' : ''}`
const loading = ref(false)
const error = ref<string | undefined>(undefined)
const info = ref<string | undefined>(undefined)

const header = computed(() => {
  switch (mode.value) {
    case 'register':
      return t('auth.local.registerTitle')
    case 'forgot':
    case 'forgot-code':
    case 'forgot-password':
      return t('auth.local.resetTitle')
    default:
      return t('auth.local.signIn')
  }
})

// "Step x of 3" for the reset flow, so people know how far along they are
const resetStep = computed(() =>
  mode.value === 'forgot'
    ? 1
    : mode.value === 'forgot-code'
      ? 2
      : mode.value === 'forgot-password'
        ? 3
        : 0,
)

watch(mode, () => {
  error.value = undefined
  if (mode.value === 'login' || mode.value === 'register' || mode.value === 'forgot') {
    password.value = ''
  }
  if (mode.value !== 'login') info.value = undefined
})
watch(visible, (v) => {
  if (!v) {
    password.value = ''
    code.value = ''
    remember.value = false
    error.value = undefined
    info.value = undefined
  }
})

// eslint-disable-next-line @typescript-eslint/no-explicit-any
function messageOf(e: any, fallback: string) {
  return e?.response?.data?.message || fallback
}

async function run(action: () => Promise<void>, fallback: string) {
  error.value = undefined
  loading.value = true
  try {
    await action()
  } catch (e) {
    error.value = messageOf(e, fallback)
  } finally {
    loading.value = false
  }
}

const submitLogin = () =>
  run(async () => {
    await currentUserStore.loginLocal(username.value, password.value, remember.value)
    password.value = ''
    visible.value = false
  }, t('auth.local.failed'))

const submitRegister = () =>
  run(async () => {
    await currentUserStore.register(username.value, email.value, password.value)
    password.value = ''
    visible.value = false
  }, t('auth.local.registerFailed'))

const submitForgot = () =>
  run(async () => {
    const res = await currentUserStore.requestPasswordReset(email.value)
    info.value = res.message
    mode.value = 'forgot-code'
  }, t('auth.local.resetFailed'))

const submitCode = () =>
  run(async () => {
    await currentUserStore.verifyPasswordReset(email.value, code.value)
    mode.value = 'forgot-password'
  }, t('auth.local.resetFailed'))

const submitNewPassword = () =>
  run(async () => {
    const res = await currentUserStore.confirmPasswordReset(email.value, code.value, password.value)
    code.value = ''
    password.value = ''
    mode.value = 'login'
    info.value = res.message
  }, t('auth.local.resetFailed'))
</script>
<template>
  <Dialog v-model:visible="visible" modal :header="header" class="w-[30rem] max-w-full">
    <template v-if="currentUserStore.localAuthEnabled">
      <!-- Sign in -->
      <form v-if="mode === 'login'" class="flex flex-col gap-3" @submit.prevent="submitLogin">
        <span v-if="info" role="status" class="text-sm text-green-700 dark:text-green-400">
          {{ info }}
        </span>
        <label class="flex flex-col gap-1 text-sm">
          <span>{{ $t('auth.local.username') }}</span>
          <InputText
            v-model="username"
            autocomplete="username"
            autocapitalize="none"
            autofocus
            size="small"
            fluid
            required
          />
        </label>
        <label class="flex flex-col gap-1 text-sm">
          <span>{{ $t('auth.password') }}</span>
          <Password
            v-model="password"
            :feedback="false"
            :input-props="{ autocomplete: 'current-password', required: true }"
            toggle-mask
            size="small"
            fluid
          />
        </label>
        <div class="flex flex-col gap-0.5">
          <div class="flex items-center gap-2">
            <Checkbox
              v-model="remember"
              input-id="remember-me"
              binary
              size="small"
              aria-describedby="remember-me-hint"
            />
            <label for="remember-me" class="text-sm">{{ $t('auth.rememberMe') }}</label>
          </div>
          <span id="remember-me-hint" class="text-xs opacity-60">
            {{
              remember ? $t('auth.rememberMeOn', { days: rememberDays }) : $t('auth.rememberMeOff')
            }}
          </span>
        </div>
        <span v-if="error" role="alert" class="text-sm text-red-600 dark:text-red-400">
          {{ error }}
        </span>
        <Button
          type="submit"
          :label="$t('auth.local.signIn')"
          :loading="loading"
          severity="contrast"
          size="small"
        />
        <div class="flex flex-wrap justify-between gap-2 text-sm">
          <button
            v-if="currentUserStore.passwordResetEnabled"
            type="button"
            class="cursor-pointer underline opacity-80 hover:opacity-100"
            @click="mode = 'forgot'"
          >
            {{ $t('auth.local.forgotPassword') }}
          </button>
          <button
            v-if="currentUserStore.registrationEnabled"
            type="button"
            class="cursor-pointer underline opacity-80 hover:opacity-100"
            @click="mode = 'register'"
          >
            {{ $t('auth.local.newUser') }}
          </button>
        </div>
      </form>

      <!-- Register -->
      <form
        v-else-if="mode === 'register'"
        class="flex flex-col gap-3"
        @submit.prevent="submitRegister"
      >
        <label class="flex flex-col gap-1 text-sm">
          <span>{{ $t('auth.local.username') }}</span>
          <InputText
            v-model="username"
            autocomplete="username"
            autocapitalize="none"
            autofocus
            size="small"
            fluid
            required
            aria-describedby="register-username-hint"
          />
          <span id="register-username-hint" class="text-xs opacity-60">
            {{ $t('auth.local.usernameHint') }}
          </span>
        </label>
        <label class="flex flex-col gap-1 text-sm">
          <span>{{ $t('auth.local.email') }}</span>
          <InputText
            v-model="email"
            type="email"
            autocomplete="email"
            size="small"
            fluid
            required
            aria-describedby="register-email-hint"
          />
          <span id="register-email-hint" class="text-xs opacity-60">
            {{ $t('auth.local.emailUse') }}
          </span>
        </label>
        <label class="flex flex-col gap-1 text-sm">
          <span>{{ $t('auth.password') }}</span>
          <Password
            v-model="password"
            :feedback="false"
            :input-props="{ autocomplete: 'new-password', required: true }"
            toggle-mask
            size="small"
            fluid
          />
        </label>
        <span v-if="error" role="alert" class="text-sm text-red-600 dark:text-red-400">
          {{ error }}
        </span>
        <Button
          type="submit"
          :label="$t('auth.local.register')"
          :loading="loading"
          severity="contrast"
          size="small"
        />
        <button
          type="button"
          class="cursor-pointer text-sm underline opacity-80 hover:opacity-100"
          @click="mode = 'login'"
        >
          {{ $t('auth.local.haveAccount') }}
        </button>
      </form>

      <!-- Reset step 1: email -->
      <form
        v-else-if="mode === 'forgot'"
        class="flex flex-col gap-3"
        @submit.prevent="submitForgot"
      >
        <span class="text-xs tracking-wide uppercase opacity-60">
          {{ $t('auth.local.step', { step: resetStep, total: 3 }) }}
        </span>
        <p class="text-sm">{{ $t('auth.local.resetIntro') }}</p>
        <label class="flex flex-col gap-1 text-sm">
          <span>{{ $t('auth.local.email') }}</span>
          <InputText
            v-model="email"
            type="email"
            autocomplete="email"
            autofocus
            size="small"
            fluid
            required
          />
        </label>
        <span v-if="error" role="alert" class="text-sm text-red-600 dark:text-red-400">
          {{ error }}
        </span>
        <Button
          type="submit"
          :label="$t('auth.local.sendCode')"
          :loading="loading"
          severity="contrast"
          size="small"
        />
        <button
          type="button"
          class="cursor-pointer text-sm underline opacity-80 hover:opacity-100"
          @click="mode = 'login'"
        >
          {{ $t('auth.local.backToSignIn') }}
        </button>
      </form>

      <!-- Reset step 2: code -->
      <form
        v-else-if="mode === 'forgot-code'"
        class="flex flex-col gap-3"
        @submit.prevent="submitCode"
      >
        <span class="text-xs tracking-wide uppercase opacity-60">
          {{ $t('auth.local.step', { step: resetStep, total: 3 }) }}
        </span>
        <p role="status" class="text-sm">{{ $t('auth.local.codeSent', { email }) }}</p>
        <label class="flex flex-col gap-1 text-sm">
          <span>{{ $t('auth.local.code') }}</span>
          <InputText
            v-model="code"
            autocomplete="one-time-code"
            autocapitalize="characters"
            spellcheck="false"
            autofocus
            placeholder="XXXX-XXXX"
            size="small"
            fluid
            required
          />
        </label>
        <span v-if="error" role="alert" class="text-sm text-red-600 dark:text-red-400">
          {{ error }}
        </span>
        <Button
          type="submit"
          :label="$t('auth.local.verifyCode')"
          :loading="loading"
          severity="contrast"
          size="small"
        />
        <button
          type="button"
          class="cursor-pointer text-sm underline opacity-80 hover:opacity-100"
          @click="mode = 'forgot'"
        >
          {{ $t('auth.local.sendAnother') }}
        </button>
      </form>

      <!-- Reset step 3: new password -->
      <form v-else class="flex flex-col gap-3" @submit.prevent="submitNewPassword">
        <span class="text-xs tracking-wide uppercase opacity-60">
          {{ $t('auth.local.step', { step: resetStep, total: 3 }) }}
        </span>
        <label class="flex flex-col gap-1 text-sm">
          <span>{{ $t('auth.local.newPassword') }}</span>
          <Password
            v-model="password"
            :feedback="false"
            :input-props="{ autocomplete: 'new-password', required: true, autofocus: true }"
            toggle-mask
            size="small"
            fluid
          />
        </label>
        <span v-if="error" role="alert" class="text-sm text-red-600 dark:text-red-400">
          {{ error }}
        </span>
        <Button
          type="submit"
          :label="$t('auth.local.savePassword')"
          :loading="loading"
          severity="contrast"
          size="small"
        />
      </form>
    </template>

    <template v-if="mode === 'login'">
      <Divider v-if="currentUserStore.localAuthEnabled && currentUserStore.authTypes.length" />

      <!-- Without local sign-in the checkbox sits above the provider buttons -->
      <div v-if="!currentUserStore.localAuthEnabled" class="mb-3 flex flex-col gap-0.5">
        <div class="flex items-center gap-2">
          <Checkbox
            v-model="remember"
            input-id="remember-me-oauth"
            binary
            size="small"
            aria-describedby="remember-me-oauth-hint"
          />
          <label for="remember-me-oauth" class="text-sm">{{ $t('auth.rememberMe') }}</label>
        </div>
        <span id="remember-me-oauth-hint" class="text-xs opacity-60">
          {{
            remember ? $t('auth.rememberMeOn', { days: rememberDays }) : $t('auth.rememberMeOff')
          }}
        </span>
      </div>

      <div class="flex flex-wrap justify-center gap-2">
        <a
          v-for="authType of currentUserStore.authTypes"
          :href="oauthHref(authType)"
          :key="authType"
          class="flex aspect-square w-[6rem] flex-col items-center justify-center gap-2 rounded-xl border border-neutral-300 p-4 dark:border-neutral-700"
        >
          <svg
            v-if="authType === 'interaapps'"
            width="24"
            height="24"
            viewBox="0 0 24 24"
            fill="none"
            xmlns="http://www.w3.org/2000/svg"
          >
            <path
              d="M1.10297 24L9.38217 0H15.052L23.3312 24H18.5634L12.2171 4.8595L5.83854 24H1.10297Z"
              fill="#4542F4"
            />
            <path d="M0 24V0H4.38121V24H0Z" fill="#4542F4" />
          </svg>

          <svg
            v-else-if="authType === 'microsoft'"
            width="28"
            height="28"
            viewBox="0 0 23 23"
            xmlns="http://www.w3.org/2000/svg"
            aria-hidden="true"
          >
            <rect x="1" y="1" width="10" height="10" fill="#F25022" />
            <rect x="12" y="1" width="10" height="10" fill="#7FBA00" />
            <rect x="1" y="12" width="10" height="10" fill="#00A4EF" />
            <rect x="12" y="12" width="10" height="10" fill="#FFB900" />
          </svg>

          <i v-else :class="`ti ti-brand-${authType} text-3xl`" />

          <span class="text-sm">{{ authType }}</span>
        </a>
      </div>
    </template>
  </Dialog>
</template>
