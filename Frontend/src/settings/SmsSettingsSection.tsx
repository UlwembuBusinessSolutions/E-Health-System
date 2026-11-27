import { useEffect, useState } from "react";
import { useForm } from "react-hook-form";
import { useMutation, useQuery, useQueryClient } from "@tanstack/react-query";
import { CheckCircle2, MessageSquare, Save } from "lucide-react";
import { getOrganizationSmsSettings, updateOrganizationSmsSettings, type UpdateOrganizationSmsSettingsPayload } from "@/shared/api/organization";
import { ApiError } from "@/shared/api/client";
import { Button } from "@/shared/components/Button";
import { Input } from "@/shared/components/Input";
import { PasswordInput } from "@/shared/components/PasswordInput";
import { Switch } from "@/shared/components/Switch";

type Values = { enabled: boolean; clientId: string; clientSecret: string };
const queryKey = ["organization", "sms-settings"];

export function SmsSettingsSection() {
  const queryClient = useQueryClient();
  const [formError, setFormError] = useState<string | null>(null);
  const [saved, setSaved] = useState(false);
  const query = useQuery({ queryKey, queryFn: getOrganizationSmsSettings });
  const { register, handleSubmit, reset, watch, setValue, setError, formState: { errors, isDirty } } = useForm<Values>({
    defaultValues: { enabled: false, clientId: "", clientSecret: "" },
  });
  const enabled = watch("enabled");

  useEffect(() => {
    if (!query.data || isDirty) return;
    reset({ enabled: query.data.enabled, clientId: query.data.clientId ?? "", clientSecret: "" });
  }, [query.data, reset, isDirty]);

  useEffect(() => {
    if (!isDirty) return;
    const warn = (event: BeforeUnloadEvent) => { event.preventDefault(); event.returnValue = ""; };
    window.addEventListener("beforeunload", warn);
    return () => window.removeEventListener("beforeunload", warn);
  }, [isDirty]);

  const mutation = useMutation({
    gcTime: 0,
    mutationFn: (values: UpdateOrganizationSmsSettingsPayload) => updateOrganizationSmsSettings(values),
    onSuccess: updated => {
      queryClient.setQueryData(queryKey, updated);
      reset({ enabled: updated.enabled, clientId: updated.clientId ?? "", clientSecret: "" });
      // React Query retains mutation variables; drop the submitted secret after saving.
      mutation.reset();
      setSaved(true);
    },
    onError: error => {
      setFormError(error instanceof ApiError ? error.message : "Couldn't save SMS settings. Try again.");
      mutation.reset();
    },
  });

  const onSubmit = (values: Values) => {
    setSaved(false);
    setFormError(null);
    const clientId = values.clientId.trim();
    const clientSecret = values.clientSecret.trim();
    if (values.enabled && !clientId) {
      setError("clientId", { message: "Enter your SMSFlow Client ID." }, { shouldFocus: true });
      return;
    }
    const idChanged = clientId !== (query.data?.clientId ?? "");
    if (!clientSecret && ((values.enabled && !query.data?.clientSecretSet) || (idChanged && query.data?.clientSecretSet))) {
      setError("clientSecret", { message: "Enter the matching SMSFlow Client Secret." }, { shouldFocus: true });
      return;
    }
    mutation.mutate({ enabled: values.enabled, clientId, clientSecret: clientSecret || undefined });
  };

  if (query.isLoading) return <p className="text-[14px] text-text-secondary">Loading SMS settings...</p>;
  if (query.isError) return (
    <div role="alert" className="flex flex-col items-start gap-3 text-[14px] text-text-secondary">
      <p>SMS settings could not be loaded.</p>
      <Button type="button" variant="secondary" loading={query.isFetching} onClick={() => void query.refetch()}>Retry</Button>
    </div>
  );

  return (
    <form onSubmit={handleSubmit(onSubmit)} onChange={() => { setSaved(false); setFormError(null); }} noValidate className="flex flex-col gap-5">
      <div className="flex items-start gap-3 rounded-xl border border-border-subtle bg-surface-raised p-4">
        <MessageSquare className="mt-0.5 size-5 shrink-0 text-brand-600" aria-hidden />
        <div>
          <p className="text-[14px] font-semibold text-text-primary">{query.data?.usable ? "SMSFlow is enabled" : "Set up SMSFlow"}</p>
          <p className="mt-1 text-[13px] leading-relaxed text-text-secondary">
            New visits automatically text the visit number to the patient's saved mobile number.
            Reception can also text a manual queue token to the entered number.
            Saving these settings does not send a test message or verify the credentials.
          </p>
        </div>
      </div>
      {formError && <div role="alert" className="rounded-lg border border-danger-500/30 bg-danger-50 px-3.5 py-2.5 text-[13.5px] text-danger-600">{formError}</div>}
      {saved && <div role="status" className="flex items-center gap-2 rounded-lg border border-success-500/30 bg-success-50 px-3.5 py-2.5 text-[13.5px] text-success-600"><CheckCircle2 className="size-4" aria-hidden />SMS settings saved.</div>}

      <fieldset disabled={mutation.isPending} className="flex min-w-0 flex-col gap-5 rounded-2xl border border-border-subtle bg-surface-raised p-5 shadow-card sm:p-6">
        <legend className="sr-only">SMSFlow credentials</legend>
        <div className="flex items-center justify-between gap-4">
          <div><p className="text-[15px] font-semibold text-text-primary">Enable SMS</p><p className="mt-1 text-[13px] text-text-secondary">Use this organization's SMSFlow account for visit and token messages.</p></div>
          <Switch checked={enabled} disabled={mutation.isPending} label="Enable SMS" onChange={checked => { setValue("enabled", checked, { shouldDirty: true }); setSaved(false); setFormError(null); }} />
        </div>
        <Input label="SMSFlow Client ID" required={enabled} autoComplete="off" maxLength={200} error={errors.clientId?.message} {...register("clientId", { maxLength: { value: 200, message: "Client ID must be 200 characters or fewer." } })} />
        <PasswordInput label="SMSFlow Client Secret" autoComplete="new-password" maxLength={500} error={errors.clientSecret?.message}
          hint={query.data?.clientSecretSet ? "A secret is saved. Leave blank to keep it, or enter a replacement." : "Enter the secret belonging to this Client ID."}
          {...register("clientSecret", { maxLength: { value: 500, message: "Client Secret must be 500 characters or fewer." } })} />
        <p className="text-[13px] leading-relaxed text-text-secondary">Use credentials from your SMSFlow account at portal.smsflow.co.za. Access tokens are obtained automatically. Your saved secret is encrypted and is never shown again.</p>
      </fieldset>

      <div className="flex flex-wrap items-center justify-between gap-3 rounded-xl border border-border-subtle bg-surface-raised p-4">
        <p role="status" className="text-[13px] text-text-secondary">{mutation.isPending ? "Saving changes..." : isDirty ? "You have unsaved changes" : saved ? "All changes saved" : "No unsaved changes"}</p>
        <div className="flex gap-2">
          <Button type="button" variant="secondary" disabled={!isDirty || mutation.isPending} onClick={() => { reset(); setSaved(false); setFormError(null); }}>Discard changes</Button>
          <Button type="submit" icon={<Save className="size-4" aria-hidden />} disabled={!isDirty} loading={mutation.isPending}>Save changes</Button>
        </div>
      </div>
    </form>
  );
}
