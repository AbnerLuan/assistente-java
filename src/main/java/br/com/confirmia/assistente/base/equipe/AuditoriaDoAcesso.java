package br.com.confirmia.assistente.base.equipe;

/**
 * Onde o acesso da equipe grava a abertura e o encerramento na auditoria do <b>cliente acessado</b> (spec F4, D10). A implementação é do módulo da auditoria (a
 * {@code base} não conhece módulo de negócio) e roda no contexto do cliente que o {@link AcessosDaEquipe} liga (o caminho explícito da equipe); quem chama garante que
 * o cliente é o do acesso. A linha leva o login do membro ({@code equipe:<login>}) de propósito: o cliente vê quem entrou (transparência, LGPD).
 */
public interface AuditoriaDoAcesso {

	void registrar(String loginDoMembro, String metodo, String rota, String alvo, int status);
}
