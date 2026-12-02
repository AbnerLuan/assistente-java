package br.com.confirmia.assistente.agenda.api;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.time.Instant;

import org.junit.jupiter.api.Test;

import br.com.confirmia.assistente.agenda.Autor;
import br.com.confirmia.assistente.agenda.ErroDaAgenda;
import br.com.confirmia.assistente.base.cliente.ContextoDoCliente;
import br.com.confirmia.assistente.base.cliente.IdDoCliente;
import br.com.confirmia.assistente.base.teste.ForaDoContexto;

/** CAG3.2 (spec AG3): horário ocupado sem encaixe é 409 com os conflitos e as alternativas, e o original fica intacto; com encaixe os dois ficam no mesmo horário; a IA não encaixa. */
class ConflitoEEncaixeRotasTest extends BaseDoCalendario {

	private static final String DIA = "2026-10-16";

	@Test
	void cag3_2_mover_para_horario_ocupado_da_409_com_conflitos_e_alternativas_e_o_original_fica_intacto() {
		marcar(DIA + "T15:00", "Bia Conflito");
		long id = marcar(DIA + "T10:00", "Ana Teste").get("id").asLong();
		var r = post(recepcao, "/compromissos/" + id + "/mover", "{\"inicio\":\"" + DIA + "T15:00\",\"encaixe\":false}");
		assertThat(status(r)).as(texto(r)).isEqualTo(409);
		var c = corpo(r);
		assertThat(c.get("codigo").asString()).isEqualTo("horario_ocupado");
		assertThat(c.get("detail").asString()).isNotBlank();
		var conflito = c.get("conflitos").get(0);
		assertThat(conflito.get("contato_nome").asString()).isEqualTo("Bia Conflito");
		assertThat(conflito.get("servico_nome").asString()).isEqualTo("Limpeza de pele");
		assertThat(conflito.get("recurso_nome").asString()).isNotBlank();
		assertThat(conflito.get("hora_local").asString()).isEqualTo("15:00");
		assertThat(conflito.get("inicio").asString()).isEqualTo(DIA + "T15:00:00-03:00");
		assertThat(c.get("alternativas")).isNotEmpty();
		assertThat(c.get("alternativas").get(0).get("hora_local").asString()).matches("[0-9]{2}:[0-9]{2}");
		assertThat(c.get("alternativas").get(0).get("texto").asString()).contains("às");
		var original = corpo(get(recepcao, "/compromissos?de=" + DIA + "&ate=" + DIA)).toString();
		assertThat(original).as("o original não saiu do lugar").contains("\"hora_local\":\"10:00\"");
	}

	@Test
	void cag3_2_marcar_em_horario_ocupado_da_409_e_so_grava_com_encaixe_e_os_dois_ficam_no_mesmo_horario() {
		marcar(DIA + "T15:00", "Bia Conflito");
		var recusado = post(recepcao, "/compromissos", corpoDeMarcar(limpeza, DIA + "T15:00", "Cris Encaixe"));
		assertThat(status(recusado)).isEqualTo(409);
		assertThat(corpo(recusado).get("conflitos").get(0).get("contato_nome").asString()).isEqualTo("Bia Conflito");
		assertThat(Long.parseLong(comoSuperusuario("SELECT count(*) FROM agenda_compromisso WHERE tenant_id = 2"))).isEqualTo(1);

		var previa = post(recepcao, "/compromissos/previa", corpoDeMarcar(limpeza, DIA + "T15:00", "Cris Encaixe"));
		assertThat(status(previa)).as(texto(previa)).isEqualTo(200);
		assertThat(corpo(previa).get("conflitos")).hasSize(1);
		assertThat(Long.parseLong(comoSuperusuario("SELECT count(*) FROM agenda_compromisso WHERE tenant_id = 2"))).as("a prévia não grava").isEqualTo(1);

		var encaixe = post(recepcao, "/compromissos", corpoDeMarcar(limpeza, DIA + "T15:00", "Cris Encaixe").replace("\"encaixe\":false", "\"encaixe\":true"));
		assertThat(status(encaixe)).as(texto(encaixe)).isEqualTo(201);
		assertThat(corpo(encaixe).get("encaixe").asBoolean()).isTrue();
		var dia = corpo(get(recepcao, "/compromissos?de=" + DIA + "&ate=" + DIA));
		assertThat(dia).hasSize(2);
		assertThat(dia.get(0).get("hora_local").asString()).isEqualTo(dia.get(1).get("hora_local").asString());
	}

	@Test
	void cag3_2_mover_com_encaixe_pela_rota_deixa_os_dois_no_mesmo_horario_e_a_ia_nao_encaixa() {
		marcar(DIA + "T15:00", "Bia Conflito");
		long id = marcar(DIA + "T10:00", "Ana Teste").get("id").asLong();
		var r = post(recepcao, "/compromissos/" + id + "/mover", "{\"inicio\":\"" + DIA + "T15:00\",\"encaixe\":true}");
		assertThat(status(r)).as(texto(r)).isEqualTo(200);
		assertThat(corpo(r).get("encaixe").asBoolean()).isTrue();
		assertThat(corpo(r).get("hora_local").asString()).isEqualTo("15:00");
		// mover de novo para um horário livre tira o encaixe: ele vale só para o horário em que foi pedido
		var livre = post(recepcao, "/compromissos/" + id + "/mover", "{\"inicio\":\"" + DIA + "T11:00\",\"encaixe\":false}");
		assertThat(status(livre)).as(texto(livre)).isEqualTo(200);
		assertThat(corpo(livre).get("encaixe").asBoolean()).isFalse();

		Instant novo = java.time.LocalDateTime.of(2026, 10, 16, 16, 0).atZone(SP).toInstant();
		assertThatThrownBy(
				() -> ForaDoContexto.chamar(() -> ContextoDoCliente.executar(new IdDoCliente(2), () -> operacoes.remarcar(id, novo, null, true, Autor.ia()))))
				.isInstanceOfSatisfying(ErroDaAgenda.class, e -> assertThat(e.codigo()).isEqualTo("encaixe_so_da_equipe"));
	}
}
