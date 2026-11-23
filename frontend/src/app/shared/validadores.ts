import { AbstractControl, ValidationErrors, ValidatorFn } from '@angular/forms';

// O backend faz strip e recusa vazio com 422: só espaços conta como não preenchido.
export function obrigatorioSemEspacos(controle: AbstractControl<string>): ValidationErrors | null {
  return controle.value?.trim() ? null : { required: true };
}

// O backend conta code points (len do Python) depois do strip; o Validators.maxLength conta
// unidades UTF-16, e um emoji valeria 2.
export function tamanhoEmCaracteres(valor: string | null | undefined): number {
  return [...(valor ?? '').trim()].length;
}

export function maximoCaracteres(limite: number): ValidatorFn {
  return (controle: AbstractControl<string>): ValidationErrors | null => {
    const tamanho = tamanhoEmCaracteres(controle.value);
    return tamanho > limite ? { maxlength: { requiredLength: limite, actualLength: tamanho } } : null;
  };
}
