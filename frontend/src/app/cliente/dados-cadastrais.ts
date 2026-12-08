import { documentoSemPontuacao, mascararDocumento } from '../shared/documento/documento';

// Spec D, D2: o formato das rotas da D1 (GET/PUT /api/conta/dados-cadastrais) e as regras de tela que não dependem de componente
// (máscaras, rótulos dos campos que faltam, o documento escondido em parte).
export const CAMPOS_CADASTRAIS = [
  'tipo_pessoa',
  'nome_do_negocio',
  'nome_legal',
  'documento',
  'responsavel_nome',
  'responsavel_papel',
  'responsavel_telefone',
  'responsavel_email',
  'responsavel_cpf',
  'cep',
  'logradouro',
  'numero',
  'complemento',
  'bairro',
  'cidade',
  'uf',
  'codigo_ibge',
  'email_fiscal',
] as const;

export type CampoCadastral = (typeof CAMPOS_CADASTRAIS)[number];
export type TipoDePessoa = 'fisica' | 'juridica';
export type BlocoDeDados = 'negocio' | 'responsavel' | 'cobranca';

export interface VisaoDosDados {
  versao: number | null;
  atualizado_em: string | null;
  dados: Partial<Record<CampoCadastral, string | null>>;
  // Só na visão do responsável: quem não é o responsável recebe só o nome do negócio
  completo?: boolean;
  faltando?: string[];
  pode_trocar_documento?: boolean;
  somente_leitura?: boolean;
}

export type RespostaDoCep =
  | { estado: 'achado'; logradouro: string; bairro: string; cidade: string; uf: string; codigo_ibge: string | null }
  | { estado: 'nao_encontrado' }
  | { estado: 'indisponivel' };

export const CAMPOS_DO_BLOCO: Record<BlocoDeDados, readonly CampoCadastral[]> = {
  negocio: ['nome_do_negocio'],
  responsavel: [
    'responsavel_nome',
    'responsavel_papel',
    'responsavel_telefone',
    'responsavel_email',
    'responsavel_cpf',
  ],
  cobranca: [
    'tipo_pessoa',
    'nome_legal',
    'documento',
    'cep',
    'logradouro',
    'numero',
    'complemento',
    'bairro',
    'cidade',
    'uf',
    'codigo_ibge',
    'email_fiscal',
  ],
};

export const UFS = [
  'AC', 'AL', 'AP', 'AM', 'BA', 'CE', 'DF', 'ES', 'GO', 'MA', 'MT', 'MS', 'MG', 'PA', 'PB', 'PR', 'PE', 'PI',
  'RJ', 'RN', 'RS', 'RO', 'RR', 'SC', 'SP', 'SE', 'TO',
] as const;

export const PAPEIS_DO_RESPONSAVEL = [
  { valor: 'dono', rotulo: 'Dono' },
  { valor: 'socio', rotulo: 'Sócio' },
  { valor: 'gerente', rotulo: 'Gerente' },
  { valor: 'outro', rotulo: 'Outro' },
] as const;

export function rotuloDoPapel(valor: string | null | undefined): string {
  return PAPEIS_DO_RESPONSAVEL.find((p) => p.valor === valor)?.rotulo ?? '';
}

export function rotuloDoTipo(tipo: string | null | undefined): string {
  return tipo === 'fisica' ? 'Pessoa física' : tipo === 'juridica' ? 'Empresa' : '';
}

export function soDigitos(texto: string): string {
  return texto.replace(/\D/g, '');
}

// 00000-000
export function mascararCep(texto: string): string {
  const d = soDigitos(texto).slice(0, 8);
  return d.length > 5 ? `${d.slice(0, 5)}-${d.slice(5)}` : d;
}

// (00) 0000-0000 ou (00) 00000-0000 (com o nono dígito)
export function mascararTelefone(texto: string): string {
  const d = soDigitos(texto).slice(0, 11);
  if (d.length <= 2) return d.length ? `(${d}` : '';
  const resto = d.slice(2);
  const corte = d.length > 10 ? 5 : 4;
  return `(${d.slice(0, 2)}) ${resto.length > corte ? `${resto.slice(0, corte)}-${resto.slice(corte)}` : resto}`;
}

// CPF (11): 000.000.000-00; CNPJ (14, com letras desde a IN RFB 2.229/2024): AA.AAA.AAA/AAAA-00. Sem tipo escolhido, a máscara acompanha o tamanho.
export function mascararDocumentoDoTipo(texto: string, tipo: string | null | undefined): string {
  if (tipo === 'fisica') return mascararDocumento(soDigitos(texto).slice(0, 11));
  if (tipo === 'juridica') return mascararParcialDeCnpj(documentoSemPontuacao(texto));
  return mascararDocumento(texto);
}

function mascararParcialDeCnpj(d: string): string {
  const grupos = [2, 3, 3, 4, 2];
  const separadores = ['.', '.', '/', '-'];
  let saida = '';
  let pos = 0;
  for (let i = 0; i < grupos.length && pos < d.length; i++) {
    if (i > 0) saida += separadores[i - 1];
    saida += d.slice(pos, pos + grupos[i]);
    pos += grupos[i];
  }
  return saida;
}

// "Nota fiscal em nome de Ana, ***.456.789-**": só o miolo do documento aparece
export function documentoEscondido(documento: string | null | undefined): string {
  const d = documentoSemPontuacao(documento ?? '');
  if (d.length === 11) return `***.${d.slice(3, 6)}.${d.slice(6, 9)}-**`;
  if (d.length === 14) return `**.***.${d.slice(5, 8)}/${d.slice(8, 12)}-**`;
  return '';
}

// "dd/mm/aaaa" de uma data ISO
export function dataDosDados(iso: string | null | undefined): string {
  const m = /^(\d{4})-(\d{2})-(\d{2})/.exec(iso ?? '');
  return m ? `${m[3]}/${m[2]}/${m[1]}` : (iso ?? '');
}

// O nome do campo como a pessoa lê na lista "Faltam: ..."
export function rotuloDoFaltante(campo: string, tipo: string | null | undefined): string {
  switch (campo) {
    case 'tipo_pessoa':
      return 'tipo de pessoa';
    case 'nome_do_negocio':
      return 'nome do negócio';
    case 'nome_legal':
      return tipo === 'juridica' ? 'razão social' : tipo === 'fisica' ? 'nome completo' : 'nome completo ou razão social';
    case 'documento':
      return tipo === 'juridica' ? 'CNPJ' : tipo === 'fisica' ? 'CPF' : 'CPF ou CNPJ';
    case 'responsavel_nome':
      return 'nome do responsável';
    case 'responsavel_papel':
      return 'papel';
    case 'responsavel_telefone':
      return 'telefone de contato';
    case 'responsavel_email':
      return 'e-mail do responsável';
    case 'cep':
      return 'CEP';
    case 'logradouro':
      return 'rua';
    case 'numero':
      return 'número';
    case 'bairro':
      return 'bairro';
    case 'cidade':
      return 'cidade';
    case 'uf':
      return 'UF';
    case 'email_fiscal':
      return 'e-mail para a nota fiscal';
    default:
      return campo;
  }
}

// Os campos que o servidor diz que faltam e que são deste bloco, já com o rótulo
export function faltantesDoBloco(
  bloco: BlocoDeDados,
  faltando: readonly string[] | undefined,
  tipo: string | null | undefined,
  // Spec X, lote 2 (DXL2.7): o servidor lista o documento como faltando também quando ele existe e o dígito verificador não confere (dado antigo); aí o aviso é "inválido", não "falta"
  documento?: string | null,
): string[] {
  const deste = CAMPOS_DO_BLOCO[bloco] as readonly string[];
  return (faltando ?? [])
    .filter((c) => deste.includes(c))
    .map((c) => (c === 'documento' && !!documento ? 'CPF ou CNPJ inválido' : rotuloDoFaltante(c, tipo)));
}
