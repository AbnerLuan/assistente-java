package br.com.confirmia.assistente.atendimento.agenda;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.LocalDateTime;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

import br.com.confirmia.assistente.base.teste.PostgresDeTeste;

/** CAG7.6 e M1: o aviso ao dono é independente do grupo (reserva própria, mesmos freios) e a IA nunca responde ao telefone do dono. */
class AvisosAoDonoTest extends BaseDoGrupoDaAgenda {

	private static final String DONO = "5542977770001";

	@Autowired
	AvisoAoGrupoDaAgenda grupoAviso;
	@Autowired
	TelefonesDoDono telefones;
	@Autowired
	ResumoDaManha resumo;

	private long evento() {
		long c = marcadoNaSegunda(90, "Maria");
		return jdbc.sql("INSERT INTO agenda_evento (compromisso_id, tipo, origem, em) VALUES (?, 'criado', 'ia', now()) RETURNING id").param(c)
				.query(Long.class).single();
	}

	@Test
	void m1_sem_grupo_o_dono_recebe_uma_vez() {
		config(numA, "grupo_interno_jid", null);
		telefones.adicionar(DONO, null);
		long ev = evento();
		assertThat(grupoAviso.avisarSe("marcado_ia", ev, numA, "✅ Marcado: Maria")).isEqualTo(AvisoAoGrupoDaAgenda.SEM_GRUPO);
		assertThat(aoTelefone(DONO)).containsExactly("✅ Marcado: Maria");
		grupoAviso.avisarSe("marcado_ia", ev, numA, "✅ Marcado: Maria");
		assertThat(aoTelefone(DONO)).as("a reserva por evento e telefone: uma vez").hasSize(1);
		assertThat(aoGrupo()).isEmpty();
	}

	@Test
	void m1_numero_parado_ou_fora_da_janela_o_dono_nao_recebe() {
		telefones.adicionar(DONO, null);
		long ev = evento();
		relogio.definir(LocalDateTime.of(2026, 10, 16, 21, 0));
		grupoAviso.avisarSe("marcado_ia", ev, numA, "✅ fora da janela");
		assertThat(aoTelefone(DONO)).isEmpty();
		relogio.definir(LocalDateTime.of(2026, 10, 16, 14, 30));
		PostgresDeTeste.compartilhado().semearComoDono(1, "UPDATE numero SET status = 'desconectado' WHERE id = " + numA);
		grupoAviso.avisarSe("marcado_ia", ev, numA, "✅ número parado");
		assertThat(aoTelefone(DONO)).isEmpty();
	}

	@Test
	void cag7_6_a_ia_nao_responde_ao_telefone_do_dono() {
		ligar("ia_primeiro");
		telefones.adicionar(DONO, null);
		roteiro(responder("Olá! Como posso ajudar?"));
		postar("atend-a", msg(DONO + "@s.whatsapp.net").texto("oi, é o dono"));
		assentar();
		assertThat(chamadas()).isEmpty();
		assertThat(aoTelefone(DONO)).isEmpty();
	}

	@Test
	void numero_apontado_depois_ganha_as_linhas_de_ignorado_do_dono() {
		telefones.adicionar(DONO, null);
		semearAg("INSERT INTO agenda_numero (numero_id, agenda_id) VALUES (" + numB + ", 1)");
		assertThat(jdbc.sql("SELECT count(*) FROM contato_ignorado WHERE numero_id = ? AND criado_por = 'agenda'").param(numB).query(Long.class).single())
				.isZero();
		resumo.voltar();
		assertThat(jdbc.sql("SELECT count(*) FROM contato_ignorado WHERE numero_id = ? AND criado_por = 'agenda'").param(numB).query(Long.class).single())
				.isEqualTo(1);
		resumo.voltar();
		assertThat(jdbc.sql("SELECT count(*) FROM contato_ignorado WHERE criado_por = 'agenda'").query(Long.class).single()).isEqualTo(2);
	}

	@Test
	void b2_telefone_que_nao_e_so_digitos_e_recusado_sem_erro_de_banco() {
		org.assertj.core.api.Assertions.assertThatThrownBy(() -> telefones.adicionar("123@lid", null))
				.isInstanceOf(br.com.confirmia.assistente.atendimento.ContatosIgnorados.Invalido.class);
		org.assertj.core.api.Assertions.assertThatThrownBy(() -> telefones.adicionar("12345", null)).isInstanceOf(RuntimeException.class);
		assertThat(telefones.adicionar("+55 (42) 97777-0002", null).telefone()).isEqualTo("5542977770002");
	}
}
