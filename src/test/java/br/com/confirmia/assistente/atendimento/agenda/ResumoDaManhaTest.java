package br.com.confirmia.assistente.atendimento.agenda;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.LocalDateTime;
import java.util.Map;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

import br.com.confirmia.assistente.agenda.AvisosDaAgenda;

/** CAG7.7 e CAG7.10: o resumo da manhã no grupo e nos telefones do dono, uma vez por dia por destino, só em dia com expediente, na janela de 08:00 às 20:00 para o dono, e o liga/desliga dos avisos. */
class ResumoDaManhaTest extends BaseDoGrupoDaAgenda {

	private static final String DONO = "5542977770001";

	@Autowired
	ResumoDaManha resumo;
	@Autowired
	AvisosDaAgenda avisos;
	@Autowired
	TelefonesDoDono telefones;

	private void segundaAs(int h, int m) {
		relogio.definir(LocalDateTime.of(2026, 10, 19, h, m, 0));
	}

	private java.util.List<String> aoDono() {
		return envios().stream().filter(e -> e.number().startsWith(DONO)).map(Enviado::text).toList();
	}

	@Test
	void cag7_7_resumo_no_grupo_uma_vez_por_dia_sem_observacao() {
		long id = marcadoNaSegunda(70, "Maria");
		semearAg("UPDATE agenda_compromisso SET observacao = 'SEGREDO DE CONSULTA' WHERE id = " + id);
		segundaAs(7, 20);
		assertThat(resumo.voltar()).as("antes da hora do resumo (07:30)").isZero();
		segundaAs(7, 40);
		assertThat(resumo.voltar()).isEqualTo(1);
		assertThat(aoGrupo()).hasSize(1);
		assertThat(aoGrupo().getFirst()).contains("1 compromisso").contains("Carla").contains("Maria").contains("Corte").doesNotContain("SEGREDO");
		assertThat(resumo.voltar()).as("uma vez por dia").isZero();
		assertThat(aoGrupo()).hasSize(1);
	}

	@Test
	void cag7_7_domingo_e_dia_sem_expediente_nao_envia() {
		relogio.definir(LocalDateTime.of(2026, 10, 18, 8, 0, 0));
		assertThat(resumo.voltar()).isZero();
		assertThat(aoGrupo()).isEmpty();
	}

	@Test
	void cag7_10_dono_recebe_so_na_janela_e_o_telefone_nao_e_atendido_pela_ia() {
		telefones.adicionar(DONO, null);
		segundaAs(7, 40);
		assertThat(resumo.voltar()).as("só o grupo: o dono fora da janela").isEqualTo(1);
		assertThat(aoDono()).isEmpty();
		segundaAs(8, 10);
		assertThat(resumo.voltar()).isEqualTo(1);
		assertThat(aoDono()).hasSize(1).first().asString().contains("compromisso");
		assertThat(jdbc.sql("SELECT count(*) FROM conversa WHERE jid LIKE ?").param(DONO + "%").query(Long.class).single()).isZero();
		assertThat(jdbc.sql("SELECT count(*) FROM contato_ignorado WHERE numero_id = ? AND criado_por = 'agenda'").param(numA).query(Long.class).single())
				.isEqualTo(1);
		assertThat(resumo.voltar()).isZero();
	}

	@Test
	void cag7_10_aviso_do_resumo_desligado_nao_envia_nada() {
		avisos.salvar(Map.of("resumo", false), null);
		segundaAs(8, 10);
		assertThat(resumo.voltar()).isZero();
		assertThat(aoGrupo()).isEmpty();
	}

	@Autowired
	AvisoAoGrupoDaAgenda grupoAviso;

	@Test
	void cag7_10_aviso_desligado_vira_pulada_sem_enviar_e_ligado_vai_ao_grupo_e_ao_dono() {
		long c = marcadoNaSegunda(71, "Maria");
		long ev1 = eventoDe(c);
		long ev2 = eventoDe(c);
		telefones.adicionar(DONO, null);
		avisos.salvar(Map.of("marcado_ia", false), null);
		segundaAs(10, 0);
		assertThat(grupoAviso.avisarSe("marcado_ia", ev1, numA, "✅ Marcado")).isEqualTo("pulada");
		assertThat(aoGrupo()).isEmpty();
		assertThat(aoDono()).isEmpty();
		assertThat(grupoAviso.avisarSe("remarcado_ia", ev2, numA, "🔁 Remarcado")).isEqualTo("enviada");
		assertThat(aoGrupo()).containsExactly("🔁 Remarcado");
		assertThat(aoDono()).containsExactly("🔁 Remarcado");
	}

	private long eventoDe(long compromisso) {
		return jdbc.sql("INSERT INTO agenda_evento (compromisso_id, tipo, origem, em) VALUES (?, 'criado', 'ia', now()) RETURNING id").param(compromisso)
				.query(Long.class).single();
	}

	@Test
	void b3_dois_numeros_no_mesmo_grupo_um_so_resumo_e_o_dono_independe_do_numero_que_envia() {
		semearAg("INSERT INTO agenda_numero (numero_id, agenda_id) VALUES (" + numB + ", 1)");
		config(numB, "grupo_interno_jid", GRUPO_INTERNO);
		telefones.adicionar(DONO, null);
		marcadoNaSegunda(72, "Maria");
		segundaAs(8, 10);
		assertThat(resumo.voltar()).as("um no grupo e um ao dono").isEqualTo(2);
		assertThat(aoGrupo()).hasSize(1);
		assertThat(aoDono()).hasSize(1);
		// o número que enviou cai e o outro assume: nada se repete (a chave é o grupo e o telefone, não o número)
		br.com.confirmia.assistente.base.teste.PostgresDeTeste.compartilhado().semearComoDono(1,
				"UPDATE numero SET status = 'desconectado' WHERE id = " + numA);
		assertThat(resumo.voltar()).isZero();
		assertThat(aoGrupo()).hasSize(1);
		assertThat(aoDono()).hasSize(1);
	}

	@Test
	void b3_passadas_duas_horas_da_hora_do_resumo_o_do_dia_e_pulado() {
		telefones.adicionar(DONO, null);
		segundaAs(9, 31);
		assertThat(resumo.voltar()).isZero();
		segundaAs(9, 29);
		assertThat(resumo.voltar()).isEqualTo(2);
		assertThat(aoGrupo()).hasSize(1);
	}

	@Test
	void cag7_7_o_resumo_traz_situacoes_pendentes_de_outros_dias_e_vaos_livres() {
		long c1 = marcadoNaSegunda(73, "Confirmada", 12);
		long c2 = marcadoNaSegunda(74, "Sem Confirmar", 13);
		long c3 = marcadoNaSegunda(75, "Pendente Hoje", 14);
		long c4 = marcadoEm(76, "Pendente Quarta", "2026-10-21", 13);
		semearAg("UPDATE agenda_compromisso SET situacao = 'confirmado' WHERE id = " + c1,
				"UPDATE agenda_compromisso SET situacao = 'pendente', pendente_ate = '2026-12-31T00:00:00Z' WHERE id IN (" + c3 + ", " + c4 + ")");
		segundaAs(7, 40);
		assertThat(resumo.voltar()).isEqualTo(1);
		String texto = aoGrupo().getFirst();
		assertThat(texto).contains("3 compromissos").contains("Carla").contains("✓ confirmado").contains("? sem confirmação").contains("⏳ pendente");
		assertThat(texto).contains("Pendentes de aprovação: 2").contains("Livre:");
		assertThat(texto.lines().filter(l -> l.startsWith("Livre:")).count()).isLessThanOrEqualTo(3);
		assertThat(c2).isPositive();
	}
}
