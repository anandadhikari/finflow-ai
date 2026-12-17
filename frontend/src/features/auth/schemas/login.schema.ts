import { z } from 'zod';

import { LIMITS } from '@/lib/constants/limits';

export const loginSchema = z.object({
  username: z
    .string()
    .trim()
    .min(1, 'Enter your username.')
    .max(LIMITS.usernameMax, `Username must be ${LIMITS.usernameMax} characters or fewer.`),
  password: z
    .string()
    .min(1, 'Enter your password.')
    .max(LIMITS.passwordMax, `Password must be ${LIMITS.passwordMax} characters or fewer.`),
});

export type LoginValues = z.infer<typeof loginSchema>;
