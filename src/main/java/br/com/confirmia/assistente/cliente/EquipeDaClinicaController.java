package br.com.confirmia.assistente.cliente;

import java.util.List;
import java.util.Map;
import java.util.Set;

import org.jspecify.annotations.Nullable;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RestController;

import br.com.confirmia.assistente.base.config.NoPerfilAtendimento;
import br.com.confirmia.assistente.base.equipe.provisionamento.EmailDeLogin;
import br.com.confirmia.assistente.base.erro.ErroHttp;
import br.com.confirmia.assistente.base.erro.Erros;
import br.com.confirmia.assistente.base.erro.Pydantic;
import br.com.confirmia.assistente.base.seguranca.ComCorpoJson;
import br.com.confirmia.assistente.base.seguranca.ExigePermissao;
import br.com.confirmia.assistente.base.seguranca.Sessao;
import br.com.confirmia.assistente.base.seguranca.SoComPainelDoCliente;
import br.com.confirmia.assistente.base.seguranca.SoNoAtendimento;
import jakarta.servlet.http.HttpServletRequest;
import tools.jackson.databind.JsonNode;

/**
 * {@code /api/cliente/usuarios*} (spec P, P4, D16): a equipe da clínica. Só o responsável da conta (função {@code cliente_equipe}); o convite é por e-mail (spec E: convidar,
 * reenviar, cancelar) e a pessoa escolhe a senha pelo link; sem {@code DELETE} da pessoa: desativa-se por {@code ativo = false} e o histórico de auditoria fica. Só existem fora da instalação e com a chave do painel do cliente ligada (senão, 404 antes da permissão).
 */
@RestController
@NoPerfilAtendimento
class EquipeDaClinicaController {

	private static final String ROTA = "/api/cliente/usuarios";
	private static final Set<String> CAMPOS_DO_CONVITE = Set.of("nome", "email", "perfil");
	private static final Set<String> CAMPOS_DA_MUDANCA = Set.of("nome", "perfil", "ativo");
	private static final List<String> PERFIS_NA_MUDANCA = List.of(PerfisDaEquipe.RECEPCAO, PerfisDaEquipe.GESTAO, PerfisDaEquipe.RESPONSAVEL);
	private static final int NOME_MAXIMO = 80;

	private final EquipeDaClinica equipe;
	private final PainelDoCliente painel;

	EquipeDaClinicaController(EquipeDaClinica equipe, PainelDoCliente painel) {
		this.equipe = equipe;
		this.painel = painel;
	}

	@GetMapping(ROTA)
	@SoNoAtendimento
	@SoComPainelDoCliente(foraDaInstalacao = true)
	@ExigePermissao(funcao = "cliente_equipe", nivel = "ver")
	List<EquipeDaClinica.Pessoa> listar() {
		semPainel();
		return equipe.listar();
	}

	@PostMapping(ROTA)
	@SoNoAtendimento
	@SoComPainelDoCliente(foraDaInstalacao = true)
	@ExigePermissao(funcao = "cliente_equipe", nivel = "editar")
	@ComCorpoJson
	ResponseEntity<EquipeDaClinica.Convite> convidar(HttpServletRequest requisicao) {
		semPainel();
		var erros = new Erros();
		var corpo = Pydantic.corpoJson(requisicao, erros);
		String nome = null;
		String email = null;
		String perfil = null;
		if (corpo != null) {
			var base = Pydantic.loc("body");
			var objeto = Pydantic.objeto(erros, base, corpo);
			if (objeto != null) {
				nome = nome(objeto, base, erros, true);
				email = email(objeto, base, erros);
				var locPerfil = Pydantic.loc(base, "perfil");
				var no = objeto.get("perfil");
				if (no == null) {
					Pydantic.faltando(erros, locPerfil);
				}
				else {
					perfil = Pydantic.literal(erros, locPerfil, no, PerfisDaEquipe.CONCEDIVEIS);
				}
				Pydantic.extraProibido(erros, base, objeto, CAMPOS_DO_CONVITE);
			}
		}
		erros.lancarSeHouver();
		var convite = equipe.convidar(sessao(requisicao), java.util.Objects.requireNonNull(nome), java.util.Objects.requireNonNull(email),
				java.util.Objects.requireNonNull(perfil));
		return ResponseEntity.status(HttpStatus.CREATED).header("Cache-Control", "no-store").contentType(MediaType.APPLICATION_JSON).body(convite);
	}

	/** Reenvia o convite de quem ainda não entrou (link novo; o anterior deixa de valer). */
	@PostMapping(ROTA + "/{id}/convite")
	@SoNoAtendimento
	@SoComPainelDoCliente(foraDaInstalacao = true)
	@ExigePermissao(funcao = "cliente_equipe", nivel = "editar")
	ResponseEntity<EquipeDaClinica.Convite> reenviar(@PathVariable("id") String idBruto, HttpServletRequest requisicao) {
		semPainel();
		var erros = new Erros();
		Long id = Pydantic.inteiroDoCaminho(erros, "id", idBruto, 1, Long.MAX_VALUE);
		erros.lancarSeHouver();
		var convite = equipe.reenviar(sessao(requisicao), java.util.Objects.requireNonNull(id));
		return ResponseEntity.ok().header("Cache-Control", "no-store").contentType(MediaType.APPLICATION_JSON).body(convite);
	}

	/** Cancela o convite de quem ainda não entrou: a pessoa sai da equipe. */
	@DeleteMapping(ROTA + "/{id}/convite")
	@SoNoAtendimento
	@SoComPainelDoCliente(foraDaInstalacao = true)
	@ExigePermissao(funcao = "cliente_equipe", nivel = "editar")
	ResponseEntity<Map<String, Boolean>> cancelar(@PathVariable("id") String idBruto, HttpServletRequest requisicao) {
		semPainel();
		var erros = new Erros();
		Long id = Pydantic.inteiroDoCaminho(erros, "id", idBruto, 1, Long.MAX_VALUE);
		erros.lancarSeHouver();
		equipe.cancelarConvite(sessao(requisicao), java.util.Objects.requireNonNull(id));
		return ResponseEntity.ok().contentType(MediaType.APPLICATION_JSON).body(Map.of("ok", true));
	}

	@PutMapping(ROTA + "/{id}")
	@SoNoAtendimento
	@SoComPainelDoCliente(foraDaInstalacao = true)
	@ExigePermissao(funcao = "cliente_equipe", nivel = "editar")
	@ComCorpoJson
	EquipeDaClinica.Pessoa atualizar(@PathVariable("id") String idBruto, HttpServletRequest requisicao) {
		semPainel();
		var erros = new Erros();
		Long id = Pydantic.inteiroDoCaminho(erros, "id", idBruto, 1, Long.MAX_VALUE);
		var corpo = Pydantic.corpoJson(requisicao, erros);
		String nome = null;
		String perfil = null;
		Boolean ativo = null;
		if (corpo != null) {
			var base = Pydantic.loc("body");
			var objeto = Pydantic.objeto(erros, base, corpo);
			if (objeto != null) {
				if (objeto.has("nome")) {
					nome = nome(objeto, base, erros, false);
				}
				if (objeto.has("perfil")) {
					perfil = Pydantic.literal(erros, Pydantic.loc(base, "perfil"), objeto.get("perfil"), PERFIS_NA_MUDANCA);
				}
				if (objeto.has("ativo")) {
					ativo = Pydantic.booleano(erros, Pydantic.loc(base, "ativo"), objeto.get("ativo"));
				}
				Pydantic.extraProibido(erros, base, objeto, CAMPOS_DA_MUDANCA);
			}
		}
		erros.lancarSeHouver();
		return equipe.atualizar(sessao(requisicao), java.util.Objects.requireNonNull(id), nome, perfil, ativo);
	}

	@PostMapping(ROTA + "/{id}/senha")
	@SoNoAtendimento
	@SoComPainelDoCliente(foraDaInstalacao = true)
	@ExigePermissao(funcao = "cliente_equipe", nivel = "editar")
	ResponseEntity<Map<String, String>> novaSenha(@PathVariable("id") String idBruto, HttpServletRequest requisicao) {
		semPainel();
		var erros = new Erros();
		Long id = Pydantic.inteiroDoCaminho(erros, "id", idBruto, 1, Long.MAX_VALUE);
		erros.lancarSeHouver();
		String senha = equipe.novaSenha(sessao(requisicao), java.util.Objects.requireNonNull(id));
		return ResponseEntity.ok().header("Cache-Control", "no-store").contentType(MediaType.APPLICATION_JSON).body(Map.of("senha_temporaria", senha));
	}

	// --- apoio ---

	/** O nome: aparado, de 1 a 80 caracteres, sem controles, separadores de linha nem marcas de direção do texto. */
	private static @Nullable String nome(JsonNode objeto, List<Object> base, Erros erros, boolean obrigatorio) {
		var loc = Pydantic.loc(base, "nome");
		var no = objeto.get("nome");
		if (no == null) {
			if (obrigatorio) {
				Pydantic.faltando(erros, loc);
			}
			return null;
		}
		if (Pydantic.surrogateSolto(erros, loc, no)) {
			return null;
		}
		String nome = Pydantic.texto(erros, loc, no, true, 1, NOME_MAXIMO, null);
		if (nome != null && nome.codePoints().anyMatch(IdentidadeDoCliente::proibido)) {
			erros.adicionar(loc, "String should not contain control characters");
			return null;
		}
		return nome;
	}

	private static @Nullable String email(JsonNode objeto, List<Object> base, Erros erros) {
		var loc = Pydantic.loc(base, "email");
		var no = objeto.get("email");
		if (no == null) {
			Pydantic.faltando(erros, loc);
			return null;
		}
		String texto = Pydantic.texto(erros, loc, no, false, null, null, null);
		if (texto == null) {
			return null;
		}
		String email = EmailDeLogin.normalizar(texto);
		if (email == null) {
			erros.adicionar(loc, "Value error, use um e-mail de 3 a 60 caracteres: letras sem acento, dígitos e . _ @ - (sem +)");
		}
		return email;
	}

	private static Sessao sessao(HttpServletRequest requisicao) {
		return (Sessao) requisicao.getAttribute(Sessao.ATRIBUTO);
	}

	/** Chave ligada, mas o pedido é da instalação: não existe. */
	private void semPainel() {
		if (!painel.modoCliente()) {
			throw new ErroHttp(404, "Not Found");
		}
	}
}
