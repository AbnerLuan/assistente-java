package br.com.confirmia.assistente.atendimento.agenda;

import static org.assertj.core.api.Assertions.assertThat;

import java.sql.SQLException;
import java.util.Map;

import org.junit.jupiter.api.Test;

import br.com.confirmia.assistente.base.teste.PostgresDeTeste;

/** CAGD.2 e CAGD.12: o telefone que comanda a agenda de outro cliente não comanda esta, e o recado de um cliente nunca lista nem avisa o contato de outro. */
class AgenteEntreClientesTest extends BaseDoAgente {

	private static final String DONO_DE_B = "5542955550001";

	private static void semearB() {
		PostgresDeTeste.compartilhado().semearComoDono(2, "INSERT INTO cliente (id, nome, situacao) VALUES (2, 'Clinica Sintetica B', 'ativo')");
		PostgresDeTeste.compartilhado().semearComoDono(2,
				"INSERT INTO numero (id, instancia, apelido, telefone, status, criado_em) VALUES (901, 'atend-b2', 'B', '5500000000901', 'conectado', now())",
				"INSERT INTO conversa (id, numero_id, jid, tipo_jid, destino_tipo, destino_modulo, autorizada, criada_em) VALUES (901, 901, "
						+ "'5542944440001@s.whatsapp.net', 'individual', 'MODULO', 'atendimento', true, now())",
				"INSERT INTO agenda (id, nome, fuso, expediente_json, ativa, modo_ia, criado_em, atualizado_em) VALUES (91, 'B', 'America/Sao_Paulo', '{}', true, "
						+ "'marca', now(), now())",
				"INSERT INTO agenda_compromisso (id, agenda_id, conversa_id, titulo, contato_nome, inicio, fim, situacao, origem, criado_em, atualizado_em) "
						+ "VALUES (991, 91, 901, 'x', 'ContatoSecretoDeB', '2026-10-19T13:00:00Z', '2026-10-19T14:00:00Z', 'marcado', 'painel', now(), now())",
				"INSERT INTO agenda_aviso_telefone (id, agenda_id, telefone, criado_em, opera) VALUES (91, 91, '" + DONO_DE_B + "', now(), true)");
	}

	private static String comoSuper(String sql) {
		try (var c = PostgresDeTeste.compartilhado().comoSuperusuario().getConnection(); var s = c.createStatement(); var r = s.executeQuery(sql)) {
			r.next();
			return r.getString(1);
		}
		catch (SQLException erro) {
			throw new IllegalStateException(erro);
		}
	}

	@Test
	void cagd2_quem_comanda_a_agenda_de_outro_cliente_nao_comanda_esta() {
		semearB();
		roteiro(ferramenta("agenda_do_dia", Map.of("data", "2026-10-19")), ferramenta("responder", resp("ok", false)));
		postar("atend-a", msg(DONO_DE_B + SUFIXO).texto("como está segunda?"));
		assentar();
		assertThat(comandos()).isZero();
		assertThat(aoTelefone(DONO_DE_B)).noneMatch(t -> t.startsWith("📋"));
	}

	@Test
	void cagd12_o_recado_nao_lista_nem_avisa_contato_de_outro_cliente() {
		semearB();
		clienteComHorario(90, "5542966660001" + SUFIXO, "DeA", 13);
		roteiro(ferramenta("agenda_recado", Map.of("texto", "Aviso", "data", "2026-10-19", "compromisso_ids", java.util.List.of(991))),
				ferramenta("responder", resp("Não achei.", false)), ferramenta("agenda_recado", recadoDeSegunda("Aviso")));
		donaDiz("avisa o 991");
		donaDiz("avisa segunda");
		assertThat(ultimaADona()).contains("DeA").doesNotContain("ContatoSecretoDeB");
		donaDiz("sim");
		enviarRecados();
		assertThat(aoTelefone("5542944440001")).isEmpty();
		assertThat(aoTelefone("5542966660001")).containsExactly("Aviso");
		assertThat(comoSuper("SELECT count(*) FROM agenda_recado_item WHERE tenant_id = 2")).isEqualTo("0");
	}
}
