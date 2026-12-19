import { Alert, Button, Group, Modal, Stack, TextInput, Textarea } from '@mantine/core';
import { type FormEvent, useState } from 'react';
import { errorMessage, isApiError } from '../../api/errors';
import { PROJECT_DESCRIPTION_MAX, PROJECT_TITLE_MAX, type ProjectInput } from '../../api/projects';

type Errors = Partial<Record<keyof ProjectInput, string>>;

function validate(values: ProjectInput): Errors {
  const errors: Errors = {};
  if (!values.title.trim()) {
    errors.title = 'Title is required';
  } else if (values.title.trim().length > PROJECT_TITLE_MAX) {
    errors.title = `Title must be at most ${PROJECT_TITLE_MAX} characters`;
  }
  if (values.description.length > PROJECT_DESCRIPTION_MAX) {
    errors.description = `Description must be at most ${PROJECT_DESCRIPTION_MAX} characters`;
  }
  return errors;
}

/** Create or edit a project. Server-side validation errors are shown on their fields. */
export function ProjectFormModal({
  opened,
  title,
  submitLabel,
  initial,
  onClose,
  onSubmit,
}: {
  opened: boolean;
  title: string;
  submitLabel: string;
  initial?: ProjectInput;
  onClose: () => void;
  onSubmit: (values: ProjectInput) => Promise<unknown>;
}) {
  return (
    <Modal opened={opened} onClose={onClose} title={title} centered>
      {/* Remount on open so the form starts from the current values. */}
      {opened && (
        <ProjectForm submitLabel={submitLabel} initial={initial} onCancel={onClose} onSubmit={onSubmit} />
      )}
    </Modal>
  );
}

function ProjectForm({
  submitLabel,
  initial,
  onCancel,
  onSubmit,
}: {
  submitLabel: string;
  initial?: ProjectInput;
  onCancel: () => void;
  onSubmit: (values: ProjectInput) => Promise<unknown>;
}) {
  const [values, setValues] = useState<ProjectInput>(initial ?? { title: '', description: '' });
  const [errors, setErrors] = useState<Errors>({});
  const [formError, setFormError] = useState<string | null>(null);
  const [submitting, setSubmitting] = useState(false);

  async function submit(event: FormEvent<HTMLFormElement>) {
    event.preventDefault();
    const clientErrors = validate(values);
    setErrors(clientErrors);
    setFormError(null);
    if (Object.keys(clientErrors).length > 0) {
      return;
    }
    setSubmitting(true);
    try {
      await onSubmit({ title: values.title.trim(), description: values.description.trim() });
    } catch (error) {
      if (isApiError(error, 400) && Object.keys(error.fieldErrors()).length > 0) {
        setErrors(error.fieldErrors());
      } else {
        setFormError(errorMessage(error));
      }
    } finally {
      setSubmitting(false);
    }
  }

  return (
    <form onSubmit={(e) => void submit(e)} noValidate>
      <Stack>
        {formError && (
          <Alert color="red" role="alert">
            {formError}
          </Alert>
        )}
        <TextInput
          label="Title"
          required
          data-autofocus
          maxLength={PROJECT_TITLE_MAX}
          value={values.title}
          error={errors.title}
          onChange={(e) => setValues({ ...values, title: e.currentTarget.value })}
        />
        <Textarea
          label="Description"
          autosize
          minRows={3}
          maxRows={10}
          maxLength={PROJECT_DESCRIPTION_MAX}
          value={values.description}
          error={errors.description}
          onChange={(e) => setValues({ ...values, description: e.currentTarget.value })}
        />
        <Group justify="flex-end">
          <Button variant="default" onClick={onCancel} disabled={submitting}>
            Cancel
          </Button>
          <Button type="submit" loading={submitting}>
            {submitLabel}
          </Button>
        </Group>
      </Stack>
    </form>
  );
}
