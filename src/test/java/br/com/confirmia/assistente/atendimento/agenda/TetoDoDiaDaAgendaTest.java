package br.com.confirmia.assistente.atendimento.agenda;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Duration;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.test.context.TestPropertySource;

import br.com.confirmia.assistente.agenda.Autor;
import br.com.confirmia.assistente.agenda.Origem;
import br.com.confirmia.assistente.agenda.PedidoDeMarcacao;

/** DG4.14 e D11: com o teto do dia atingido, o vencimento avisa a equipe duas vezes com tipos distintos: o "venceu" e o "limite" (a equipe sabe que precisa avisar o contato). */
@TestPropertySource(properties = "assistente.agenda.envios.teto-por-numero-dia=1")
class TetoDoDiaDaAgendaTest extends BaseDaAgendaNaIa {

	@Autowired
	EfeitosDaAgenda efeitos;

	@Test
	void vencimento_no_teto_avisa_venceu_e_limite_e_nao_manda_ao_contato() {
		config(numA, "grupo_interno_jid", GRUPO_INTERNO);
		ligar("ia_primeiro");
		cliente("oi");
		var inicio = java.time.LocalDateTime.of(2026, 10, 19, 15, 0).atZone(java.time.ZoneId.of("America/Sao_Paulo")).toInstant();
		var c = operacoesDaAgenda
				.marcar(new PedidoDeMarcacao(1, 1L, null, inicio, null, null, new PedidoDeMarcacao.Contato(convA(), "Ana", null), Origem.IA, false, true, "",
						"WA-TETO", Autor.ia()));
		esperarAte(() -> !enviadasAo(GRUPO_INTERNO).isEmpty(), 15);
		relogio.avancar(Duration.ofHours(8));
		relogio.avancar(Duration.ofMinutes(5));
		// 14:30 + 8h05 = 22:35: fora da janela; avança até as 08:30 do dia seguinte
		relogio.avancar(Duration.ofHours(10));
		// O teto é 1 (o mínimo que a configuração aceita): uma confirmação reservada hoje já o esgota
		semearAg("INSERT INTO agenda_envio (numero_id, compromisso_id, tipo, referencia_inicio, reservada_em, estado) VALUES (" + numA + ", " + c.id()
				+ ", 'confirmacao', '2026-10-01T12:00:00Z', '" + relogio.instant() + "', 'enviada')");
		operacoesDaAgenda.expirarVencidos();
		esperarAte(() -> enviadasAo(GRUPO_INTERNO).size() >= 3, 15);
		efeitos.varrer();
		var grupo = enviadasAo(GRUPO_INTERNO);
		assertThat(grupo).anyMatch(t -> t.startsWith("⌛ Venceu sem aprovação"));
		assertThat(grupo).anyMatch(t -> t.startsWith("⚠️ Limite diário de mensagens da agenda"));
		assertThat(enviadasAo(CLI)).as("acima do teto o contato não recebe").isEmpty();
		assertThat(c.id()).isPositive();
	}
}
