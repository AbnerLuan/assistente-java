package br.com.confirmia.assistente.agenda;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Duration;
import java.time.Instant;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.test.context.TestPropertySource;

import br.com.confirmia.assistente.agenda.infra.LacoDaExpiracao;
import br.com.confirmia.assistente.base.teste.ForaDoContexto;
import br.com.confirmia.assistente.base.teste.PostgresDeTeste;
import br.com.confirmia.assistente.base.teste.TesteDaEquipe;

/** CAG1.9 (no contexto): uma volta do laço percorre os clientes ativos e vence o pendente só de quem tem a chave geral e a função {@code agenda}. */
@Timeout(240)
@TestPropertySource(properties = {"assistente.perfil=ATENDIMENTO", "assistente.evolution-instance=atend-teste", "assistente.painel-cliente.ativo=true",
		"assistente.atendimento.provedor=nuvem", "assistente.anthropic-api-key=chave-falsa-curta", "assistente.agenda.ativo=true"})
class LacoDaExpiracaoNoContextoTest extends TesteDaEquipe {

	@Autowired
	LacoDaExpiracao laco;

	private static void semearAgendaComPendente(long cliente, Instant pendenteAte) {
		PostgresDeTeste.compartilhado().semearComoDono(cliente,
				"INSERT INTO agenda (id, nome, fuso, criado_em, atualizado_em) VALUES (" + cliente + ", 'A', 'America/Sao_Paulo', now(), now())",
				"INSERT INTO agenda_recurso (id, agenda_id, tipo, nome) VALUES (" + cliente + ", " + cliente + ", 'profissional', 'Carla')",
				"INSERT INTO agenda_servico (id, agenda_id, nome, duracao_min) VALUES (" + cliente + ", " + cliente + ", 'Corte', 60)",
				"INSERT INTO agenda_compromisso (id, agenda_id, servico_id, contato_nome, inicio, fim, situacao, origem, pendente_ate, criado_em, atualizado_em) VALUES ("
						+ cliente + ", "
						+ cliente + ", " + cliente + ", 'Ana', '2026-12-10T13:00:00Z', '2026-12-10T14:00:00Z', 'pendente', 'ia', '" + pendenteAte
						+ "', now(), now())",
				"INSERT INTO agenda_ocupacao (compromisso_id, recurso_id, periodo) VALUES (" + cliente + ", " + cliente
						+ ", tstzrange('2026-12-10T13:00:00Z', '2026-12-10T14:00:00Z', '[)'))");
	}

	@Test
	void a_volta_vence_so_o_pendente_do_cliente_com_a_funcao() {
		criarCliente(2, "Com a função", "ativo");
		criarCliente(3, "Sem a função", "ativo");
		Instant vencido = relogio.instant().minus(Duration.ofHours(1));
		semearAgendaComPendente(2, vencido);
		semearAgendaComPendente(3, vencido);
		var r = pedirFora("PUT", "/api/equipe/clientes/2/acessos/agenda", tokenDoDonoDaEquipe(), "{\"ligada\":true,\"motivo\":\"teste da agenda\"}");
		assertThat(status(r)).as(texto(r)).isEqualTo(200);

		int vencidos = ForaDoContexto.chamar(() -> laco.voltarEmCadaCliente());

		assertThat(vencidos).isEqualTo(1);
		assertThat(comoSuperusuario("SELECT situacao FROM agenda_compromisso WHERE tenant_id = 2")).isEqualTo("cancelado");
		assertThat(comoSuperusuario("SELECT situacao FROM agenda_compromisso WHERE tenant_id = 3")).as("sem a função, a agenda não é tocada")
				.isEqualTo("pendente");
		assertThat(comoSuperusuario("SELECT count(*) FROM agenda_ocupacao WHERE tenant_id = 2")).isEqualTo("0");
		assertThat(comoSuperusuario("SELECT count(*) FROM agenda_ocupacao WHERE tenant_id = 3")).isEqualTo("1");
		assertThat(comoSuperusuario("SELECT tipo || ':' || origem FROM agenda_evento WHERE tenant_id = 2")).isEqualTo("expirado:sistema");
	}
}
