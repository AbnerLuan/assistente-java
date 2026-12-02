// Os textos da confirmação da véspera e do lembrete do dia (spec AG5, DG5.11): a conferência e a montagem da prévia, com as mesmas regras do servidor
// (o servidor é quem vale: o 422 dele aparece no campo). Nenhum dado de contato real entra aqui: a prévia usa um compromisso de exemplo.

export const CHAVES_DO_TEXTO = ['nome', 'servico', 'dia', 'hora', 'profissional', 'negocio'] as const;
export const LIMITE_DO_TEXTO = 300;

export interface ValoresDoTexto {
  nome: string;
  servico: string;
  dia: string;
  hora: string;
  profissional: string;
  negocio: string;
}

// O compromisso de exemplo da prévia
export const EXEMPLO_DA_CONFIRMACAO: ValoresDoTexto = {
  nome: 'Ana',
  servico: 'Limpeza de pele',
  dia: 'amanhã, quinta, 12/12',
  hora: '15:00',
  profissional: 'Carla',
  negocio: 'Seu negócio',
};
export const EXEMPLO_DO_LEMBRETE: ValoresDoTexto = { ...EXEMPLO_DA_CONFIRMACAO, dia: 'hoje' };

// A mensagem de erro em português, ou null se o modelo serve (1 a 300 caracteres depois de aparar, com {dia} e {hora}, só as chaves conhecidas)
export function conferirModelo(bruto: string): string | null {
  const texto = bruto.trim();
  const tamanho = Array.from(texto).length;
  if (tamanho < 1 || tamanho > LIMITE_DO_TEXTO) return `informe de 1 a ${LIMITE_DO_TEXTO} caracteres, ou deixe em branco`;
  const chaves = new Set<string>();
  let i = 0;
  while (i < texto.length) {
    const c = texto[i];
    if (c === '}') return 'tem uma chave } sem abrir: use {nome}, {servico}, {dia}, {hora}, {profissional} ou {negocio}';
    if (c !== '{') {
      i++;
      continue;
    }
    const fecha = texto.indexOf('}', i);
    const abre = texto.indexOf('{', i + 1);
    if (fecha < 0 || (abre >= 0 && abre < fecha)) return 'tem uma chave { sem fechar: feche com }';
    const chave = texto.slice(i + 1, fecha);
    if (!(CHAVES_DO_TEXTO as readonly string[]).includes(chave)) {
      return `a chave {${chave}} não existe: use {nome}, {servico}, {dia}, {hora}, {profissional} ou {negocio}`;
    }
    chaves.add(chave);
    i = fecha + 1;
  }
  return chaves.has('dia') && chaves.has('hora') ? null : 'o texto precisa ter {dia} e {hora}';
}

function arrumar(texto: string): string {
  return texto.replace(/[ \t]{2,}/g, ' ').replace(/ +([,.!?;:])/g, '$1').trim();
}

// Com o modelo vazio vale o padrão do servidor (que só leva o profissional quando a agenda tem mais de um ativo; a prévia mostra o caso com profissional)
export function montarTexto(modelo: string, tipo: 'confirmacao' | 'lembrete', v: ValoresDoTexto): string {
  const limpo = modelo.trim();
  if (!limpo) {
    return tipo === 'confirmacao'
      ? `Oi, ${v.nome}! Confirmando seu horário de ${v.servico} ${v.dia}, às ${v.hora}, com ${v.profissional}. Pode confirmar respondendo *sim*? Se precisar mudar, é só falar aqui.`
      : `Lembrete: seu horário de ${v.servico} é hoje às ${v.hora}. Até já!`;
  }
  const valores = v as unknown as Record<string, string>;
  return arrumar(limpo.replace(/\{([^{}]*)\}/g, (_, chave: string) => valores[chave] ?? ''));
}
