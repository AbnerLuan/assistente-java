import type { Page } from '@playwright/test';

// QA do lote 3: a API simulada de e2e/api.ts não conhece a agenda; este complemento responde o calendário com expediente de segunda a sábado, 06:00 a 17:00, e (opcional) um compromisso
// de terça às 18:00. Registrado depois de simularApi, vale primeiro.
export interface AgendaSimulada {
  expediente: Record<string, string[][]>;
  compromissoDaTerca18?: boolean;
}

const DIAS = ['dom', 'seg', 'ter', 'qua', 'qui', 'sex', 'sab'];
export const SEG_A_SAB_06_17: Record<string, string[][]> = Object.fromEntries(['seg', 'ter', 'qua', 'qui', 'sex', 'sab'].map((d) => [d, [['06:00', '17:00']]]));

function aaaaMmDd(d: Date): string {
  return new Intl.DateTimeFormat('en-CA', { timeZone: 'America/Sao_Paulo' }).format(d);
}

export async function simularAgenda(pagina: Page, agenda: AgendaSimulada): Promise<void> {
  const hoje = aaaaMmDd(new Date());
  await pagina.route('**/api/cliente/agenda**', async (rota) => {
    const caminho = new URL(rota.request().url()).pathname;
    const json = (corpo: unknown) => rota.fulfill({ status: 200, contentType: 'application/json', body: JSON.stringify(corpo) });
    if (rota.request().method() !== 'GET') return json({});
    if (caminho === '/api/cliente/agenda')
      return json({
        agenda: { fuso: 'America/Sao_Paulo', ativa: true, modo_ia: 'ia_primeiro', passo_min: 30, expediente: agenda.expediente },
        recursos: [{ id: 1, tipo: 'profissional', nome: 'Ana Exemplo', ordem: 1, expediente: null }],
        servicos: [{ id: 1, nome: 'Avaliação', duracao_min: 30, exige_profissional: true, ativo: true }],
        pode_configurar: true,
        pode_avisar_contato: true,
        pode_abrir_conversa: true,
        hoje,
      });
    if (caminho === '/api/cliente/agenda/compromissos' && agenda.compromissoDaTerca18) {
      // A terça do intervalo pedido (de..ate): o calendário pede a semana visível
      const de = new URL(rota.request().url()).searchParams.get('de') ?? hoje;
      let dataTerca = '';
      for (let i = 0; i < 7 && !dataTerca; i++) {
        const dia = new Date(new Date(`${de}T12:00:00Z`).getTime() + i * 86_400_000);
        if (dia.getUTCDay() === 2) dataTerca = dia.toISOString().slice(0, 10);
      }
      return json([
        {
          id: 1,
          inicio: `${dataTerca}T18:00:00-03:00`,
          fim: `${dataTerca}T18:30:00-03:00`,
          data_local: dataTerca,
          hora_local: '18:00',
          hora_fim_local: '18:30',
          situacao: 'confirmado',
          origem: 'painel',
          encaixe: false,
          servico: { id: 1, nome: 'Avaliação' },
          titulo: null,
          contato: { nome: 'Contato Exemplo', telefone: null, conversa_id: null },
          recursos: [{ id: 1, tipo: 'profissional', nome: 'Ana Exemplo' }],
          observacao: null,
          pendente_ate: null,
          acoes: [],
        },
      ]);
    }
    return json([]);
  });
}
export { DIAS };
