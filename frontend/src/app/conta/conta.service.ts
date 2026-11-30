import { Injectable, inject } from '@angular/core';
import { HttpClient } from '@angular/common/http';
import { Observable } from 'rxjs';
import {
  AceiteDoCliente,
  CadastroIn,
  ConfigDaConta,
  ContaDoCliente,
  FormularioDeAtivacao,
  RespostasDoFormulario,
  SituacaoDaConta,
  TermoVigente,
} from '../core/api';

// Spec C1: os termos (públicos) e os aceites do cliente da sessão.
@Injectable({ providedIn: 'root' })
export class ContaService {
  private readonly http = inject(HttpClient);

  // prefixo_conexao: com o que o identificador de uma conexão nova começa (vazio para o cliente da instalação)
  conta(): Observable<ContaDoCliente> {
    return this.http.get<ContaDoCliente>('/api/conta');
  }

  termos(): Observable<TermoVigente[]> {
    return this.http.get<TermoVigente[]>('/api/conta/termos');
  }

  texto(documento: string, versao: string): Observable<string> {
    return this.http.get(
      `/api/conta/termos/${encodeURIComponent(documento)}/${encodeURIComponent(versao)}`,
      { responseType: 'text' },
    );
  }

  aceites(): Observable<AceiteDoCliente[]> {
    return this.http.get<AceiteDoCliente[]>('/api/conta/aceites');
  }

  // Spec P1: o usuário logado troca só o próprio nome (o e-mail de acesso não muda)
  trocarNome(nome: string): Observable<{ nome: string }> {
    return this.http.put<{ nome: string }>('/api/conta/nome', { nome });
  }

  // Spec C2: o que a tela precisa saber antes de mostrar "Criar conta" (nunca 404)
  config(): Observable<ConfigDaConta> {
    return this.http.get<ConfigDaConta>('/api/conta/config');
  }

  // O cadastro não leva senha: quem abre o link do e-mail escolhe a senha (a conta nunca nasce com a senha de quem só digitou o e-mail)
  cadastrar(corpo: CadastroIn): Observable<{ ok: boolean }> {
    return this.http.post<{ ok: boolean }>('/api/conta/cadastro', corpo);
  }

  reenviar(email: string): Observable<{ ok: boolean }> {
    return this.http.post<{ ok: boolean }>('/api/conta/verificar/reenviar', { email });
  }

  esqueci(email: string): Observable<{ ok: boolean }> {
    return this.http.post<{ ok: boolean }>('/api/conta/senha/esqueci', { email });
  }

  redefinir(token: string, senha: string): Observable<{ ok: boolean }> {
    return this.http.post<{ ok: boolean }>('/api/conta/senha/redefinir', { token, senha });
  }

  situacao(): Observable<SituacaoDaConta> {
    return this.http.get<SituacaoDaConta>('/api/conta/situacao');
  }

  aceitar(documentos: { documento: string; versao: string }[]): Observable<{ ok: boolean }> {
    return this.http.post<{ ok: boolean }>('/api/conta/aceites', { documentos });
  }

  // Spec C3: o formulário de ativação (o rascunho salva a cada passo; o envio é uma vez, com os quatro aceites)
  ativacao(): Observable<FormularioDeAtivacao> {
    return this.http.get<FormularioDeAtivacao>('/api/conta/ativacao');
  }

  salvarAtivacao(respostas: RespostasDoFormulario): Observable<FormularioDeAtivacao> {
    return this.http.put<FormularioDeAtivacao>('/api/conta/ativacao', { respostas });
  }

  enviarAtivacao(aceites: { documento: string; versao: string }[]): Observable<FormularioDeAtivacao> {
    return this.http.post<FormularioDeAtivacao>('/api/conta/ativacao/enviar', { aceites });
  }
}
