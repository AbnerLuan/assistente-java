// Spec D, D3: o que a equipe e o cliente compartilham dos dados cadastrais: rótulos dos campos, máscaras e a data no fuso de São Paulo.
// As regras de validação são as do servidor (RegrasDosDados): se mudar aqui, muda lá.
import {
  cnpjValido,
  cpfValido,
  documentoSemPontuacao,
  mascararDocumento,
} from './documento/documento';

export const ROTULOS_DOS_CAMPOS: Record<string, string> = {
  tipo_pessoa: 'Tipo de pessoa',
  nome_do_negocio: 'Nome do negócio',
  nome_legal: 'Nome legal',
  documento: 'CPF ou CNPJ',
  responsavel_nome: 'Nome do responsável',
  responsavel_papel: 'Papel do responsável',
  responsavel_telefone: 'Telefone do responsável',
  responsavel_email: 'E-mail do responsável',
  responsavel_cpf: 'CPF do responsável',
  cep: 'CEP',
  logradouro: 'Rua',
  numero: 'Número',
  complemento: 'Complemento',
  bairro: 'Bairro',
  cidade: 'Cidade',
  uf: 'UF',
  codigo_ibge: 'Código do IBGE',
  email_fiscal: 'E-mail para a nota fiscal',
};

export const PAPEIS: { valor: string; rotulo: string }[] = [
  { valor: 'dono', rotulo: 'Dono' },
  { valor: 'socio', rotulo: 'Sócio' },
  { valor: 'gerente', rotulo: 'Gerente' },
  { valor: 'outro', rotulo: 'Outro' },
];

export const TIPOS_DE_PESSOA: { valor: string; rotulo: string }[] = [
  { valor: 'fisica', rotulo: 'Pessoa física' },
  { valor: 'juridica', rotulo: 'Empresa' },
];

export const UFS =
  'AC AL AP AM BA CE DF ES GO MA MT MS MG PA PB PR PE PI RJ RN RS RO RR SC SP SE TO'.split(' ');

export const rotuloDoCampo = (campo: string): string => ROTULOS_DOS_CAMPOS[campo] ?? campo;

export const soDigitos = (texto: string, max: number): string =>
  texto.replace(/\D/g, '').slice(0, max);

export function mascararCep(texto: string): string {
  const d = soDigitos(texto, 8);
  return d.length > 5 ? `${d.slice(0, 5)}-${d.slice(5)}` : d;
}

// Telefone com DDD de 10 ou 11 dígitos: (11) 91234-5678 ou (11) 1234-5678
export function mascararTelefone(texto: string): string {
  const d = soDigitos(texto, 11);
  if (!d) return '';
  if (d.length <= 2) return `(${d}`;
  const corte = d.length > 10 ? 7 : 6;
  return d.length < 7
    ? `(${d.slice(0, 2)}) ${d.slice(2)}`
    : `(${d.slice(0, 2)}) ${d.slice(2, corte)}-${d.slice(corte)}`;
}

export function mascararCpf(texto: string): string {
  const d = soDigitos(texto, 11);
  return (
    [d.slice(0, 3), d.slice(3, 6), d.slice(6, 9)].filter(Boolean).join('.') +
    (d.length > 9 ? `-${d.slice(9)}` : '')
  );
}

// O valor guardado (só dígitos/letras) como a pessoa lê, para mostrar e para preencher o campo
export function documentoLegivel(documento: string | null): string {
  return documento ? mascararDocumento(documento) : '';
}

export function erroDoDocumentoDoTipo(tipo: string | null, texto: string): string | null {
  const d = documentoSemPontuacao(texto);
  if (!d) return null;
  if (tipo === 'fisica') return d.length === 11 && cpfValido(d) ? null : 'CPF inválido';
  if (tipo === 'juridica') return d.length === 14 && cnpjValido(d) ? null : 'CNPJ inválido';
  return d.length === 11
    ? cpfValido(d)
      ? null
      : 'CPF inválido'
    : d.length === 14
      ? cnpjValido(d)
        ? null
        : 'CNPJ inválido'
      : 'CPF ou CNPJ inválido';
}

export function erroDoTelefone(texto: string): string | null {
  const d = soDigitos(texto, 11);
  return !d || /^\d{10,11}$/.test(d) ? null : 'Telefone com DDD: 10 ou 11 dígitos';
}

export function erroDoEmail(texto: string): string | null {
  const t = texto.trim();
  return !t || /^[^@\s]+@[^@\s.]+(\.[^@\s.]+)+$/.test(t) ? null : 'E-mail inválido';
}

export function erroDoCep(texto: string): string | null {
  const d = soDigitos(texto, 8);
  return !d || d.length === 8 ? null : 'CEP precisa ter 8 dígitos';
}

export function erroDoCpf(texto: string): string | null {
  const d = soDigitos(texto, 11);
  return !d || (d.length === 11 && cpfValido(d)) ? null : 'CPF inválido';
}

// "2026-11-29 16:50:00.123+00", "2026-11-29T16:50:00Z" ou sem fuso (vale UTC) -> "29/11/2026 13:50" no horário de São Paulo
export function dataDeSaoPaulo(texto: string | null): string {
  if (!texto) return '—';
  let t = texto.trim().replace(' ', 'T');
  if (/[+-]\d{2}$/.test(t)) t += ':00';
  if (!/(Z|[+-]\d{2}:\d{2})$/.test(t)) t += 'Z';
  const d = new Date(t);
  if (Number.isNaN(d.getTime())) return '—';
  const p = new Intl.DateTimeFormat('pt-BR', {
    timeZone: 'America/Sao_Paulo',
    day: '2-digit',
    month: '2-digit',
    year: 'numeric',
    hour: '2-digit',
    minute: '2-digit',
    hourCycle: 'h23',
  }).formatToParts(d);
  const v = (tipo: string) => p.find((x) => x.type === tipo)?.value ?? '';
  return `${v('day')}/${v('month')}/${v('year')} ${v('hour')}:${v('minute')}`;
}

// Os campos que faltam como texto, para o tooltip: "Faltam: Nome legal, CEP"
export function textoDoQueFalta(faltando: readonly string[]): string {
  return `Faltam: ${faltando.map(rotuloDoCampo).join(', ')}`;
}
