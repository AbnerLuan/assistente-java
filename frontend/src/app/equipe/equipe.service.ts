import { Injectable, inject } from '@angular/core';
import { HttpClient, HttpParams } from '@angular/common/http';
import { Observable } from 'rxjs';
import {
  AcessoAberto,
  AceiteManualNovo,
  AtendimentoNovo,
  ListaDeAtualizacoes,
  ClienteCriado,
  ClienteDoSuporte,
  ClienteNovo,
  ContaDeTesteMarcada,
  DadosCadastraisDaEquipe,
  DecisaoDoCadastro,
  FichaDoCadastro,
  ListaDeAprovados,
  BasesEmBlocoUnico,
  FichaDoCliente,
  FilaDeCadastros,
  ResultadoDoCep,
} from '../core/api';

// Spec I2, CAI2.5: um membro da equipe e a permissão "pode publicar a IA" de hoje (só o dono lê e muda).
export interface MembroDaEquipe {
  id: number;
  login: string;
  nome: string;
  papel: 'dono' | 'equipe';
  publicar_ia: boolean;
  motivo: string | null;
  por: string | null;
  em: string | null;
}

// Spec U5, U24: uma linha da tela Pessoas (nunca a senha nem o hash). A senha provisória só vem na resposta que cria ou redefine.
export interface PessoaDaEquipe {
  id: number;
  login: string;
  nome: string;
  papel: 'dono' | 'equipe';
  ativo: boolean;
  trocar_senha: boolean;
  ultimo_login_em: string | null;
}

export type PessoaCriada = PessoaDaEquipe & { senha_provisoria: string };

// Spec C1: rotas da equipe sobre clientes. Nada daqui guarda a resposta: a senha temporária fica só na tela que a pediu.
@Injectable({ providedIn: 'root' })
export class EquipeService {
  private readonly http = inject(HttpClient);

  criarCliente(cliente: ClienteNovo): Observable<ClienteCriado> {
    return this.http.post<ClienteCriado>('/api/equipe/clientes', cliente);
  }

  registrarAceite(clienteId: number, aceite: AceiteManualNovo): Observable<{ ok: boolean }> {
    return this.http.post<{ ok: boolean }>(`/api/equipe/clientes/${clienteId}/aceites`, aceite);
  }

  // Spec Suporte, S3: abre o acesso da F4 em modo "ver". O token da resposta vai direto para a aba nova (VerComoService); este painel não o guarda.
  abrirAcessoParaVer(clienteId: number): Observable<AcessoAberto> {
    return this.http.post<AcessoAberto>(`/api/equipe/clientes/${clienteId}/acesso`, { modo: 'ver' });
  }

  // Spec C3: a fila de aprovação (só a equipe; o servidor responde 403 "master" aos demais)
  cadastros(): Observable<FilaDeCadastros> {
    return this.http.get<FilaDeCadastros>('/api/equipe/cadastros');
  }

  // Spec H: o que mudou no sistema (só a equipe)
  atualizacoes(): Observable<ListaDeAtualizacoes> {
    return this.http.get<ListaDeAtualizacoes>('/api/equipe/atualizacoes');
  }

  // Spec K1, G3: os aprovados dos últimos 7 dias
  aprovados(): Observable<ListaDeAprovados> {
    return this.http.get<ListaDeAprovados>('/api/equipe/cadastros/aprovados');
  }

  cadastro(id: number): Observable<FichaDoCadastro> {
    return this.http.get<FichaDoCadastro>(`/api/equipe/cadastros/${id}`);
  }

  aprovar(id: number, plano: string): Observable<DecisaoDoCadastro> {
    return this.http.post<DecisaoDoCadastro>(`/api/equipe/cadastros/${id}/aprovar`, { plano });
  }

  recusar(id: number, motivo: string): Observable<DecisaoDoCadastro> {
    return this.http.post<DecisaoDoCadastro>(`/api/equipe/cadastros/${id}/recusar`, { motivo });
  }

  // Spec Suporte, S1: a lista da fotografia, na ordem de atenção (a ordem é do servidor); a situação filtra.
  clientesDoSuporte(situacao?: string): Observable<ClienteDoSuporte[]> {
    const params = situacao ? new HttpParams().set('situacao', situacao) : undefined;
    return this.http.get<ClienteDoSuporte[]>('/api/equipe/suporte/clientes', { params });
  }

  // Spec U14: as contas com a base em bloco único (só contagens e nomes de cliente)
  basesEmBlocoUnico(): Observable<BasesEmBlocoUnico> {
    return this.http.get<BasesEmBlocoUnico>('/api/equipe/suporte/bases-em-bloco-unico');
  }

  // Spec X, lote 6 (X20): marcar ou tirar a marca de conta de teste (motivo de 3 a 500 caracteres)
  marcarContaDeTeste(clienteId: number, contaDeTeste: boolean, motivo: string): Observable<ContaDeTesteMarcada> {
    return this.http.put<ContaDeTesteMarcada>(`/api/equipe/clientes/${clienteId}/conta-de-teste`, { conta_de_teste: contaDeTeste, motivo });
  }

  // Spec Suporte, S2: a ficha vem toda da camada da equipe (abrir a ficha não é acesso ao cliente).
  ficha(clienteId: number): Observable<FichaDoCliente> {
    return this.http.get<FichaDoCliente>(`/api/equipe/suporte/clientes/${clienteId}`);
  }

  // Spec Suporte, S2, D6 e D7: o registro não se edita; o resumo é texto livre e nunca é guardado fora da tela que o digitou.
  registrarAtendimento(clienteId: number, atendimento: AtendimentoNovo): Observable<{ id: number; em: string; canal: string; minutos: number }> {
    return this.http.post<{ id: number; em: string; canal: string; minutos: number }>(
      `/api/equipe/suporte/clientes/${clienteId}/atendimentos`,
      atendimento,
    );
  }

  // Spec D, D3: os dados cadastrais do cliente (vigente + histórico + Asaas), a gravação pela equipe, a nova tentativa no Asaas e a busca de CEP
  dadosCadastrais(clienteId: number): Observable<DadosCadastraisDaEquipe> {
    return this.http.get<DadosCadastraisDaEquipe>(`/api/equipe/clientes/${clienteId}/dados-cadastrais`);
  }

  salvarDadosCadastrais(clienteId: number, campos: Partial<Record<string, string | null>>): Observable<DadosCadastraisDaEquipe> {
    return this.http.put<DadosCadastraisDaEquipe>(`/api/equipe/clientes/${clienteId}/dados-cadastrais`, campos);
  }

  atualizarNoAsaas(clienteId: number): Observable<{ atualizado: boolean }> {
    return this.http.post<{ atualizado: boolean }>(`/api/equipe/clientes/${clienteId}/dados-cadastrais/asaas`, {});
  }

  cep(cep: string): Observable<ResultadoDoCep> {
    return this.http.get<ResultadoDoCep>(`/api/equipe/cep/${cep}`);
  }

  // Spec T2: a paleta do painel da equipe (uma só para a instalação)
  tema(): Observable<{ tema: string }> {
    return this.http.get<{ tema: string }>('/api/equipe/tema');
  }

  gravarTema(tema: string): Observable<{ tema: string }> {
    return this.http.put<{ tema: string }>('/api/equipe/tema', { tema });
  }

  // Spec I2, CAI2.5: quem da equipe pode publicar a IA
  membros(): Observable<MembroDaEquipe[]> {
    return this.http.get<MembroDaEquipe[]>('/api/equipe/membros');
  }

  publicarIa(id: number, ligada: boolean, motivo: string): Observable<MembroDaEquipe> {
    return this.http.put<MembroDaEquipe>(`/api/equipe/membros/${id}/publicar-ia`, { ligada, motivo });
  }

  // Spec U5, U24: a tela Pessoas (só o dono)
  pessoas(): Observable<PessoaDaEquipe[]> {
    return this.http.get<PessoaDaEquipe[]>('/api/equipe/membros/todos');
  }

  criarPessoa(login: string, nome: string): Observable<PessoaCriada> {
    return this.http.post<PessoaCriada>('/api/equipe/membros', { login, nome });
  }

  mudarAtivo(id: number, ativo: boolean): Observable<PessoaDaEquipe> {
    return this.http.put<PessoaDaEquipe>(`/api/equipe/membros/${id}/ativo`, { ativo });
  }

  novaSenhaDaPessoa(id: number): Observable<{ senha_provisoria: string }> {
    return this.http.post<{ senha_provisoria: string }>(`/api/equipe/membros/${id}/senha`, {});
  }
}
