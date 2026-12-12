import { RetomadaDoCliente } from './configurar.service';

// Spec X lote 3 (DXL3.1, DXL3.2, DXL3.4): os textos do acompanhado e da retomada, na língua do cliente. Funções puras, sem relógio nem rede.

// O instante de hoje no fuso, no formato do servidor (AAAA-MM-DDTHH:mm:ss), para comparar com o término do acompanhado como texto
export function agoraNoFuso(fuso: string, agora: Date = new Date()): string {
  let partes: Intl.DateTimeFormatPart[];
  try {
    partes = new Intl.DateTimeFormat('en-CA', {
      timeZone: fuso,
      year: 'numeric',
      month: '2-digit',
      day: '2-digit',
      hour: '2-digit',
      minute: '2-digit',
      second: '2-digit',
      hourCycle: 'h23',
    }).formatToParts(agora);
  } catch {
    return agoraNoFuso('America/Sao_Paulo', agora);
  }
  const p = (tipo: string) => partes.find((x) => x.type === tipo)?.value ?? '00';
  return `${p('year')}-${p('month')}-${p('day')}T${p('hour')}:${p('minute')}:${p('second')}`;
}

// "dd/mm" de um instante ISO local do servidor; ilegível não vira texto
export function diaEMes(iso: string | null | undefined): string | null {
  const m = /^(\d{4})-(\d{2})-(\d{2})/.exec(iso ?? '');
  return m ? `${m[3]}/${m[2]}` : null;
}

// A linha de "Como responde" no acompanhado: a data enquanto vale; vencida (ou sem data), só que termina quando a equipe concluir
export function linhaDoAcompanhado(ate: string | null | undefined, fuso: string, agora: Date = new Date()): string {
  const data = diaEMes(ate);
  if (ate && data && ate > agoraNoFuso(fuso, agora)) {
    return `Primeira semana: a IA sugere as respostas e a equipe do Deu Retorno acompanha. Termina em ${data} ou quando você pedir.`;
  }
  return 'A IA sugere as respostas e a equipe do Deu Retorno acompanha. Termina quando a equipe concluir o acompanhamento.';
}

export function textoDasTentativas(dias: number[]): string {
  const unidade = dias.length > 0 && dias.every((d) => d === 1) ? 'dia' : 'dias';
  if (dias.length === 0) return 'Nenhuma tentativa configurada.';
  const lista =
    dias.length === 1 ? String(dias[0]) : `${dias.slice(0, -1).join(', ')} e ${dias[dias.length - 1]}`;
  return `${lista} ${unidade} depois da última mensagem`;
}

// As linhas da aba "Retomada" (só leitura): o estado, as tentativas, o que aconteceu nos últimos 30 dias e a quem pedir mudança
export function linhasDaRetomada(r: RetomadaDoCliente): string[] {
  const linhas: string[] = [];
  if (r.estado === 'ligada') linhas.push('Ligada');
  else if (r.estado === 'pausada') linhas.push('Pausada por segurança; a equipe já está vendo');
  else linhas.push('Desligada');
  if (r.estado !== 'desligada') {
    linhas.push(textoDasTentativas(r.tentativas_dias));
    const { enviadas_30_dias: e, responderam_30_dias: r2 } = r;
    linhas.push(
      `Nos últimos 30 dias, em todos os seus números: ${e} ${e === 1 ? 'cliente recebeu' : 'clientes receberam'}, ${r2} ${r2 === 1 ? 'respondeu' : 'responderam'}`,
    );
  }
  linhas.push('Para mudar, fale com a gente.');
  return linhas;
}
