package br.com.confirmia.assistente.base.avisos;

import java.time.LocalDateTime;

import org.junit.jupiter.api.BeforeEach;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.test.context.TestPropertySource;

import br.com.confirmia.assistente.base.teste.BaseDoCadastro;
import br.com.confirmia.assistente.base.teste.PostgresDeTeste;

/**
 * Base dos testes dos avisos jurídicos (spec J): a base do cadastro (ATENDIMENTO, carteiro falso, e-mail na hora) com a chave dos avisos ligada e o laço de 5 minutos
 * desligado (os testes chamam a volta direto, com o relógio fixo). Nenhum dado real: endereços de {@code exemplo.test}.
 */
@TestPropertySource(properties = {"assistente.avisos-juridicos.ativo=true", "assistente.avisos-juridicos.tarefas-de-fundo=false"})
abstract class BaseDosAvisos extends BaseDoCadastro {

	/** O dia 27/10/2026 às 09:00 (fuso do relógio de teste): o dia em que faltam 3 dias para o fim do teste de 30/10. */
	protected static final LocalDateTime DIA_DO_AVISO = LocalDateTime.of(2026, 10, 27, 9, 0);

	@BeforeEach
	void relogioNoDiaDoAviso() {
		relogio.definir(DIA_DO_AVISO);
	}

	/**
	 * Um cliente com o responsável (o usuário ativo de menor id com {@code atendimento_exclusao} em editar, a regra do painel) e, depois dele, um segundo usuário sem
	 * permissão nenhuma que nunca deve receber.
	 */
	protected void clienteComResponsavel(long cliente, String situacao, String emailDoResponsavel) {
		PostgresDeTeste.compartilhado().semearComoDono(cliente,
				"INSERT INTO cliente (id, nome, situacao) VALUES (" + cliente + ", 'Clinica Sintetica " + cliente + "', '" + situacao + "')");
		PostgresDeTeste.compartilhado().semearComoDono(cliente,
				"INSERT INTO painel_usuario (id, login, nome, senha_hash, trocar_senha, criado_em, atualizado_em) VALUES (" + cliente * 100 + ", '"
						+ emailDoResponsavel
						+ "', 'Responsavel', 'x', false, now(), now())",
				"INSERT INTO painel_permissao (usuario_id, funcao, nivel) VALUES (" + cliente * 100 + ", 'atendimento_exclusao', 'editar')",
				"INSERT INTO painel_usuario (id, login, nome, senha_hash, trocar_senha, criado_em, atualizado_em) VALUES (" + (cliente * 100 + 1) + ", 'outro"
						+ cliente
						+ "@exemplo.test', 'Outro', 'x', false, now(), now())");
	}

	/** A equipe aprovou o cliente neste instante (o dia 1 do teste). */
	protected void aprovadoEm(long cliente, String instanteComOffset) {
		executarNaCamada("INSERT INTO equipe.ativacao (cliente_id, responsavel_usuario_id, nicho, origem, criado_em, aprovado_em) VALUES (" + cliente
				+ ", 1, 'estetica', 'equipe', now(), '" + instanteComOffset + "')");
	}

	/** Uma assinatura criada em {@code criadoEm} com o fim do teste em {@code testeAte} (pode ser nulo). */
	protected void assinatura(long cliente, String estado, String criadoEm, String testeAte) {
		executarNaCamada("INSERT INTO equipe.plano (id, codigo, nome, preco_mensal_centavos) VALUES (1, 'essencial', 'Essencial', 1000) ON CONFLICT DO NOTHING",
				"INSERT INTO equipe.assinatura (cliente_id, plano_id, periodicidade, estado, teste_ate, criado_em, atualizado_em) VALUES (" + cliente
						+ ", 1, 'mensal', '" + estado + "', " + (testeAte == null ? "NULL" : "'" + testeAte + "'") + ", '" + criadoEm + "', now())");
	}

	protected void executarNaCamada(String... comandos) {
		naCamada(j -> {
			for (String comando : comandos) {
				j.sql(comando).update();
			}
			return null;
		});
	}

	/** Uma contagem como superusuário (passa pelo RLS): o que cada cliente tem de verdade. */
	protected static long contar(String consulta) {
		return JdbcClient.create(PostgresDeTeste.compartilhado().comoSuperusuario()).sql(consulta).query(Long.class).single();
	}

	protected static long avisosGravados(long cliente) {
		return contar("SELECT count(*) FROM aviso_juridico WHERE tenant_id = " + cliente);
	}
}
