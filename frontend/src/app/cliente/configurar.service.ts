import { Injectable, inject } from '@angular/core';
import { HttpClient } from '@angular/common/http';
import { Observable } from 'rxjs';

// Spec P, P2 (D6): a configuração da IA que o cliente edita sozinho. Só estes campos; nada técnico passa por aqui.
export type ComoResponde = 'ia_primeiro' | 'humano_primeiro' | 'so_fora_do_horario' | 'desligado';
// "acompanhado": a equipe configurou um acompanhamento; só ela muda (o cliente não pode gravar este valor).
export type ComoRespondeNaTela = ComoResponde | 'acompanhado';

export const DIAS_DA_SEMANA = ['seg', 'ter', 'qua', 'qui', 'sex', 'sab', 'dom'] as const;
export type DiaDaSemana = (typeof DIAS_DA_SEMANA)[number];
export type FaixaDeHorario = [string, string];
// Os dias com as faixas ["08:00", "12:00"]; "feriados" (AAAA-MM-DD) segue como está.
export type HorarioDoCliente = Partial<Record<DiaDaSemana, FaixaDeHorario[]>> & { feriados?: string[] };

export interface AtendimentoDoCliente {
  como_responde: ComoRespondeNaTela;
  instrucoes: string;
  informacoes: string;
  // Spec I, I4: a base veio com as respostas do cadastro sugeridas nas seções vazias (ainda não salvas)
  base_sugerida?: boolean;
  // Spec U5, lote 7 (U19c): os exemplos do modelo do segmento da conta, por seção (só no GET); sem a seção, a tela usa o exemplo que já tem
  exemplos_das_secoes?: Partial<Record<'servicos' | 'perguntas' | 'endereco' | 'pagamento' | 'outras', string>>;
  horario: HorarioDoCliente | null;
  fuso: string;
  mensagem_ao_passar: string;
  avisar_sem_resposta_min: number;
  // Spec X lote 3 (DXL3.2): o término previsto do acompanhado (ISO local no fuso do número), só quando a resposta é "acompanhado"
  acompanhado_ate?: string | null;
  // Spec X lote 3 (DXL3.4): a retomada em leitura; null quando a função está desligada (a aba não aparece)
  retomada?: RetomadaDoCliente | null;
}

export interface RetomadaDoCliente {
  estado: 'ligada' | 'pausada' | 'desligada';
  tentativas_dias: number[];
  enviadas_30_dias: number;
  responderam_30_dias: number;
}

export type GravacaoDoAtendimento = Partial<Omit<AtendimentoDoCliente, 'como_responde' | 'acompanhado_ate' | 'retomada'>> & {
  como_responde?: ComoResponde;
};

// A lista fechada de fusos do Brasil (o servidor recusa outro).
export const FUSOS_DO_BRASIL: { valor: string; rotulo: string }[] = [
  { valor: 'America/Sao_Paulo', rotulo: 'Brasília (São Paulo, Rio, Sul, Sudeste)' },
  { valor: 'America/Manaus', rotulo: 'Manaus (Amazonas)' },
  { valor: 'America/Cuiaba', rotulo: 'Cuiabá (Mato Grosso)' },
  { valor: 'America/Campo_Grande', rotulo: 'Campo Grande (Mato Grosso do Sul)' },
  { valor: 'America/Bahia', rotulo: 'Salvador (Bahia)' },
  { valor: 'America/Fortaleza', rotulo: 'Fortaleza (Ceará)' },
  { valor: 'America/Recife', rotulo: 'Recife (Pernambuco)' },
  { valor: 'America/Belem', rotulo: 'Belém (Pará)' },
  { valor: 'America/Maceio', rotulo: 'Maceió (Alagoas)' },
  { valor: 'America/Araguaina', rotulo: 'Araguaína (Tocantins)' },
  { valor: 'America/Santarem', rotulo: 'Santarém (Pará)' },
  { valor: 'America/Porto_Velho', rotulo: 'Porto Velho (Rondônia)' },
  { valor: 'America/Boa_Vista', rotulo: 'Boa Vista (Roraima)' },
  { valor: 'America/Rio_Branco', rotulo: 'Rio Branco (Acre)' },
  { valor: 'America/Eirunepe', rotulo: 'Eirunepé (Amazonas, oeste)' },
  { valor: 'America/Noronha', rotulo: 'Fernando de Noronha' },
];

@Injectable({ providedIn: 'root' })
export class ConfigurarService {
  private readonly http = inject(HttpClient);

  obter(numeroId: number): Observable<AtendimentoDoCliente> {
    return this.http.get<AtendimentoDoCliente>(`/api/cliente/atendimento/${numeroId}`);
  }

  // Spec O, O7: copia a configuração de outro número do mesmo cliente para este
  copiar(numeroId: number, origemId: number): Observable<AtendimentoDoCliente> {
    return this.http.post<AtendimentoDoCliente>(`/api/cliente/atendimento/${numeroId}/copiar-de/${origemId}`, {});
  }

  gravar(numeroId: number, corpo: GravacaoDoAtendimento): Observable<AtendimentoDoCliente> {
    return this.http.put<AtendimentoDoCliente>(`/api/cliente/atendimento/${numeroId}`, corpo);
  }
}
