// Espera do cliente que aguarda um colaborador: contas usadas pelo Aguardando e pela lista de conversas.

// Minutos inteiros de espera (data do banco, hora local sem fuso).
export function minutosDeEspera(desde: string, agora: number): number | null {
  const inicio = Date.parse(desde);
  if (Number.isNaN(inicio)) return null;
  return Math.max(0, Math.floor((agora - inicio) / 60_000));
}

// Spec 31: "menos de 1 min", "45 min", "1 h", "22 h 30 min", "1 dia", "1 dia 1 h", "3 dias".
export function textoDeEspera(minutos: number): string {
  if (minutos < 1) return 'menos de 1 min';
  if (minutos < 60) return `${minutos} min`;
  if (minutos < 1440) {
    const h = Math.floor(minutos / 60);
    const m = minutos % 60;
    return m ? `${h} h ${m} min` : `${h} h`;
  }
  const dias = Math.floor(minutos / 1440);
  const horas = Math.floor((minutos % 1440) / 60);
  return `${dias === 1 ? '1 dia' : `${dias} dias`}${horas ? ` ${horas} h` : ''}`;
}

export type Urgencia = 'neutra' | 'alerta' | 'erro';

// Spec 37, D10: neutro abaixo do limiar, alerta até o dobro dele (inclusive), erro depois.
export function urgenciaDaEspera(minutos: number | null, limiar: number): Urgencia {
  if (minutos === null || minutos < limiar) return 'neutra';
  return minutos <= limiar * 2 ? 'alerta' : 'erro';
}
