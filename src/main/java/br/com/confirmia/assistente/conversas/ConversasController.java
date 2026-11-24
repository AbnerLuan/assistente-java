package br.com.confirmia.assistente.conversas;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RestController;

import br.com.confirmia.assistente.historico.ExibicaoDeMensagem;
import br.com.confirmia.assistente.conversas.ModelosDeConversa.ConversaIn;
import br.com.confirmia.assistente.conversas.ModelosDeConversa.ConversaUpdate;
import br.com.confirmia.assistente.conversas.ModelosDeConversa.DestinoIn;
import br.com.confirmia.assistente.custos.RelatorioDeCustos;
import br.com.confirmia.assistente.base.seguranca.ComCorpoJson;
import br.com.confirmia.assistente.base.erro.ErroHttp;
import br.com.confirmia.assistente.base.erro.Erros;
import br.com.confirmia.assistente.base.seguranca.ExigePermissao;
import br.com.confirmia.assistente.base.config.Perfil;
import br.com.confirmia.assistente.base.erro.Pydantic;
import br.com.confirmia.assistente.base.banco.TextoParaBanco;
import br.com.confirmia.assistente.numeros.banco.DestinosDeNumero;
import br.com.confirmia.assistente.numeros.banco.Destino;
import br.com.confirmia.assistente.numeros.banco.ErroDeRegra;
import br.com.confirmia.assistente.base.whatsapp.Jids;
import jakarta.servlet.http.HttpServletRequest;
import tools.jackson.databind.JsonNode;

/**
 * /api/conversas (rotas.py:1342-1634): lista, detalhe, cadastro, edição, destino, limpar, mensagens, fatos, perfil, resumo e
 * custos. Só mexem no banco. A ordem das validações é a do FastAPI: o 422 de caminho, query e corpo (numa lista só), depois o
 * 404 {@code Conversa não encontrado}, por último as regras do handler (409 e 422 com {@code detail} em texto).
 */
@RestController
class ConversasController {

	private static final String ROTA = "/api/conversas";
	private static final String ROTA_ID = ROTA + "/{id}";
	private static final String NAO_ENCONTRADA = "Conversa não encontrado";

	private final RepositorioDeConversas repositorio;
	private final ConsultaDeConversas consulta;
	private final DestinosDeNumero destinos;
	private final HistoricoMigrado historico;
	private final RelatorioDeCustos custos;
	private final Perfil perfil;

	ConversasController(RepositorioDeConversas repositorio, ConsultaDeConversas consulta, DestinosDeNumero destinos,
			HistoricoMigrado historico, RelatorioDeCustos custos, Perfil perfil) {
		this.repositorio = repositorio;
		this.consulta = consulta;
		this.destinos = destinos;
		this.historico = historico;
		this.custos = custos;
		this.perfil = perfil;
	}

	@ExceptionHandler(ErroDeRegra.class)
	ResponseEntity<Map<String, String>> regra(ErroDeRegra erro) {
		return ResponseEntity.status(erro.status()).contentType(MediaType.APPLICATION_JSON)
				.body(Map.of("detail", erro.detail()));
	}

	// --- lista, detalhe, cadastro, edição, apagar ---

	@GetMapping(ROTA)
	@ExigePermissao(funcao = "conversas", nivel = "ver")
	List<Map<String, Object>> listar(HttpServletRequest requisicao) {
		var erros = new Erros();
		Long numeroId = Pydantic.inteiroDaConsulta(requisicao, erros, "numero_id", 1, Long.MAX_VALUE);
		Boolean autorizada = Pydantic.booleanoDaConsulta(requisicao, erros, "autorizada");
		erros.lancarSeHouver();
		var filtros = new ArrayList<String>();
		var parametros = new ArrayList<Object>();
		if (numeroId != null) {
			filtros.add("c.numero_id = ?");
			parametros.add(numeroId);
		}
		if (autorizada != null) {
			filtros.add("c.autorizada = ?");
			parametros.add(autorizada ? 1 : 0);
		}
		return consulta.consultar(filtros.isEmpty() ? "" : "WHERE " + String.join(" AND ", filtros), parametros.toArray());
	}

	@GetMapping(ROTA_ID)
	@ExigePermissao(funcao = "conversas", nivel = "ver")
	Map<String, Object> obter(@PathVariable("id") String idBruto) {
		return detalhe(idDoCaminho(idBruto));
	}

	@PostMapping(ROTA)
	@ExigePermissao(funcao = "conversas", nivel = "editar")
	@ComCorpoJson
	ResponseEntity<Map<String, Object>> cadastrar(HttpServletRequest requisicao) {
		var erros = new Erros();
		ConversaIn corpo = ModelosDeConversa.lerConversaIn(Pydantic.corpoJson(requisicao, erros), erros);
		erros.lancarSeHouver();

		String jid = Jids.normalizar(corpo.jid());
		long numeroId = numeroDaConversa(corpo.numeroId());
		var destino = new Destino(corpo.destinoTipo(), corpo.destinoId(), corpo.destinoModulo());
		destinos.validar(destino, perfil.atendimento());
		var cadastro = repositorio.cadastrar(numeroId, jid, corpo.apelido(), destino, corpo.autorizada(), corpo.responderSempre());
		return ResponseEntity.status(cadastro.existia() ? HttpStatus.OK : HttpStatus.CREATED)
				.contentType(MediaType.APPLICATION_JSON).body(detalhe(cadastro.id()));
	}

	/** numero_da_conversa: sem numero_id, o principal. */
	private long numeroDaConversa(Long numeroId) {
		if (numeroId == null) {
			return repositorio.numeroPrincipal().orElseThrow(() -> new ErroHttp(409,
					"Não há número principal: defina a conexão principal no .env do servidor e reinicie o bot"));
		}
		if (!repositorio.numeroExiste(numeroId)) {
			throw new ErroHttp(422, "Número " + numeroId + " não existe");
		}
		return numeroId;
	}

	@PutMapping(ROTA_ID)
	@ExigePermissao(funcao = "conversas", nivel = "editar")
	@ComCorpoJson
	Map<String, Object> atualizar(@PathVariable("id") String idBruto, HttpServletRequest requisicao) {
		var erros = new Erros();
		Long id = Pydantic.inteiroDoCaminho(erros, "id", idBruto, 1, Long.MAX_VALUE);
		ConversaUpdate corpo = ModelosDeConversa.lerConversaUpdate(Pydantic.corpoJson(requisicao, erros), erros);
		erros.lancarSeHouver();

		Map<String, Object> conversa = existente(id);
		if (Boolean.TRUE.equals(corpo.autorizada()) && conversa.get("destino_tipo") == null) {
			throw new ErroHttp(409, "Defina o destino (PUT /api/conversas/{id}/destino) antes de autorizar");
		}
		var campos = new LinkedHashMap<String, Object>();
		if (corpo.apelido().enviado()) {
			campos.put("apelido", corpo.apelido().valor());
		}
		if (corpo.autorizada() != null) {
			campos.put("autorizada", corpo.autorizada() ? 1 : 0);
		}
		if (corpo.responderSempre() != null) {
			campos.put("responder_sempre", corpo.responderSempre() ? 1 : 0);
		}
		if (corpo.limiteDiarioUsd().enviado()) {
			Double novo = corpo.limiteDiarioUsd().valor();
			campos.put("limite_diario_usd", novo);
			// Limite novo: se ele estourar ainda hoje, o usuário é avisado de novo (uma vez)
			if (diferente(novo, conversa.get("limite_diario_usd"))) {
				campos.put("limite_avisado_em", null);
			}
		}
		repositorio.atualizar(id, campos);
		return detalhe(id);
	}

	/** {@code !=} do Python entre float ou None: 2 e 2.0 são iguais, e null só é igual a null. */
	private static boolean diferente(Double novo, Object gravado) {
		return novo == null ? gravado != null : gravado == null || novo.doubleValue() != ((Number) gravado).doubleValue();
	}

	@DeleteMapping(ROTA_ID)
	@ExigePermissao(funcao = "conversas", nivel = "editar")
	ResponseEntity<Void> apagar(@PathVariable("id") String idBruto) {
		long id = idDoCaminho(idBruto);
		existente(id);
		repositorio.excluir(id);
		return ResponseEntity.noContent().build();
	}

	// --- destino, limpar ---

	@PutMapping(ROTA_ID + "/destino")
	@ExigePermissao(funcao = "conversas", nivel = "editar")
	@ComCorpoJson
	Map<String, Object> mudarDestino(@PathVariable("id") String idBruto, HttpServletRequest requisicao) {
		var erros = new Erros();
		Long id = Pydantic.inteiroDoCaminho(erros, "id", idBruto, 1, Long.MAX_VALUE);
		DestinoIn corpo = ModelosDeConversa.lerDestinoIn(Pydantic.corpoJson(requisicao, erros), erros);
		erros.lancarSeHouver();

		existente(id);
		var destino = new Destino(corpo.tipo(), corpo.id(), corpo.modulo());
		destinos.validar(destino, perfil.atendimento());
		repositorio.mudarDestino(id, destino);
		return detalhe(id);
	}

	@PostMapping(ROTA_ID + "/limpar")
	@ExigePermissao(funcao = "conversas", nivel = "editar")
	Map<String, Object> limpar(@PathVariable("id") String idBruto) {
		long id = idDoCaminho(idBruto);
		existente(id);
		repositorio.limparContexto(id);
		return detalhe(id);
	}

	// --- mensagens ---

	/** Mais novas primeiro; {@code proximo} é o id da última quando a página veio cheia. */
	@GetMapping(ROTA_ID + "/mensagens")
	@ExigePermissao(funcao = "conversas", nivel = "ver")
	Map<String, Object> mensagens(@PathVariable("id") String idBruto, HttpServletRequest requisicao) {
		var erros = new Erros();
		Long id = Pydantic.inteiroDoCaminho(erros, "id", idBruto, 1, Long.MAX_VALUE);
		Long antesDe = Pydantic.inteiroDaConsulta(requisicao, erros, "antes_de", 1, Long.MAX_VALUE);
		Long limiteLido = Pydantic.inteiroDaConsulta(requisicao, erros, "limite", 1, 200);
		erros.lancarSeHouver();
		int limite = limiteLido == null ? 50 : limiteLido.intValue();

		Map<String, Object> conversa = existente(id);
		List<Map<String, Object>> mensagens = repositorio.mensagens(id, antesDe != null ? antesDe : Long.MAX_VALUE, limite);
		Object proximo = mensagens.size() == limite ? mensagens.getLast().get("id") : null;
		boolean grupo = "grupo".equals(conversa.get("tipo_jid"));
		// Só o histórico importado de MEU_JID pode ter blocos JSON (foiMigrada confere a conversa); resposta gravada depois é texto
		var limites = conversa.get("jid").equals(historico.meuJid()) ? historico.limitesDaMigracao() : null;
		for (Map<String, Object> m : mensagens) {
			boolean migrada = historico.foiMigrada(((Number) m.get("id")).longValue(), ((Number) m.get("conversa_id")).longValue(),
					(String) m.get("criado_em"), limites);
			var exibicao = ExibicaoDeMensagem.paraExibicao((String) m.get("conteudo"), (String) m.get("papel"), grupo, migrada);
			m.put("tipo", exibicao.tipo());
			m.put("autor", exibicao.autor());
			m.put("texto", exibicao.texto());
		}
		var corpo = new LinkedHashMap<String, Object>();
		corpo.put("mensagens", mensagens);
		corpo.put("proximo", proximo);
		return corpo;
	}

	// --- fatos ---

	@GetMapping(ROTA_ID + "/fatos")
	@ExigePermissao(funcao = "conversas", nivel = "ver")
	List<Map<String, Object>> fatos(@PathVariable("id") String idBruto) {
		long id = idDoCaminho(idBruto);
		existente(id);
		return repositorio.fatos(id);
	}

	@PostMapping(ROTA_ID + "/fatos")
	@ExigePermissao(funcao = "conversas", nivel = "editar")
	@ComCorpoJson
	ResponseEntity<Map<String, Object>> adicionarFato(@PathVariable("id") String idBruto, HttpServletRequest requisicao) {
		var erros = new Erros();
		Long id = Pydantic.inteiroDoCaminho(erros, "id", idBruto, 1, Long.MAX_VALUE);
		String texto = ModelosDeConversa.lerTexto(Pydantic.corpoJson(requisicao, erros), erros, "texto", true, 1, null);
		erros.lancarSeHouver();

		existente(id);
		return ResponseEntity.status(HttpStatus.CREATED).contentType(MediaType.APPLICATION_JSON)
				.body(repositorio.adicionarFato(id, texto));
	}

	@DeleteMapping(ROTA_ID + "/fatos/{fato_id}")
	@ExigePermissao(funcao = "conversas", nivel = "editar")
	ResponseEntity<Void> apagarFato(@PathVariable("id") String idBruto, @PathVariable("fato_id") String fatoBruto) {
		var erros = new Erros();
		Long id = Pydantic.inteiroDoCaminho(erros, "id", idBruto, 1, Long.MAX_VALUE);
		Long fatoId = Pydantic.inteiroDoCaminho(erros, "fato_id", fatoBruto, 1, Long.MAX_VALUE);
		erros.lancarSeHouver();

		existente(id);
		if (!repositorio.apagarFato(id, fatoId)) {
			throw new ErroHttp(404, "Fato não encontrado nesta conversa");
		}
		return ResponseEntity.noContent().build();
	}

	// --- perfil ---

	@GetMapping(ROTA_ID + "/perfil")
	@ExigePermissao(funcao = "conversas", nivel = "ver")
	Map<String, Object> obterPerfil(@PathVariable("id") String idBruto) {
		long id = idDoCaminho(idBruto);
		Map<String, Object> conversa = existente(id);
		return repositorio.perfil(id).orElseGet(() -> {
			var vazio = new LinkedHashMap<String, Object>();
			vazio.put("jid", conversa.get("jid"));
			vazio.put("conteudo_md", "");
			vazio.put("atualizado_em", null);
			return vazio;
		});
	}

	@PutMapping(ROTA_ID + "/perfil")
	@ExigePermissao(funcao = "conversas", nivel = "editar")
	@ComCorpoJson
	Map<String, Object> gravarPerfil(@PathVariable("id") String idBruto, HttpServletRequest requisicao) {
		var erros = new Erros();
		Long id = Pydantic.inteiroDoCaminho(erros, "id", idBruto, 1, Long.MAX_VALUE);
		String conteudo = ModelosDeConversa.lerTexto(Pydantic.corpoJson(requisicao, erros), erros, "conteudo_md", false, null, null);
		erros.lancarSeHouver();

		existente(id);
		TextoParaBanco.exigirGravavel(conteudo);
		return repositorio.gravarPerfil(id, conteudo);
	}

	// --- resumo ---

	@GetMapping(ROTA_ID + "/resumo")
	@ExigePermissao(funcao = "conversas", nivel = "ver")
	Map<String, Object> obterResumo(@PathVariable("id") String idBruto) {
		return resumoSaida(existente(idDoCaminho(idBruto)));
	}

	/** Troca o resumo das mensagens que já saíram da janela. A janela não muda. */
	@PutMapping(ROTA_ID + "/resumo")
	@ExigePermissao(funcao = "conversas", nivel = "editar")
	@ComCorpoJson
	Map<String, Object> gravarResumo(@PathVariable("id") String idBruto, HttpServletRequest requisicao) {
		var erros = new Erros();
		Long id = Pydantic.inteiroDoCaminho(erros, "id", idBruto, 1, Long.MAX_VALUE);
		String resumo = ModelosDeConversa.lerTexto(Pydantic.corpoJson(requisicao, erros), erros, "resumo", true, 1,
				ModelosDeConversa.LIMITE_RESUMO);
		erros.lancarSeHouver();

		existente(id);
		repositorio.gravarResumo(id, resumo);
		return resumoSaida(existente(id));
	}

	/** O que saiu da janela deixa de ir ao Claude; as mensagens continuam no banco. */
	@DeleteMapping(ROTA_ID + "/resumo")
	@ExigePermissao(funcao = "conversas", nivel = "editar")
	ResponseEntity<Void> apagarResumo(@PathVariable("id") String idBruto) {
		long id = idDoCaminho(idBruto);
		existente(id);
		repositorio.gravarResumo(id, null);
		return ResponseEntity.noContent().build();
	}

	private static Map<String, Object> resumoSaida(Map<String, Object> conversa) {
		var saida = new LinkedHashMap<String, Object>();
		saida.put("jid", conversa.get("jid"));
		Object resumo = conversa.get("resumo");
		saida.put("resumo", resumo == null ? "" : resumo);
		saida.put("atualizado_em", conversa.get("resumo_atualizado_em"));
		return saida;
	}

	// --- custos ---

	@GetMapping(ROTA_ID + "/custos")
	@ExigePermissao(funcao = "conversas", nivel = "ver")
	Map<String, Object> custosDaConversa(@PathVariable("id") String idBruto) {
		long id = idDoCaminho(idBruto);
		Object limite = existente(id).get("limite_diario_usd");
		return custos.resumoDaConversa(id, limite == null ? null : ((Number) limite).doubleValue());
	}

	// --- apoio ---

	private static long idDoCaminho(String bruto) {
		var erros = new Erros();
		Long id = Pydantic.inteiroDoCaminho(erros, "id", bruto, 1, Long.MAX_VALUE);
		erros.lancarSeHouver();
		return id;
	}

	/** conversa_existente: 404 {@code Conversa não encontrado} (no masculino, como o achar() do Python). */
	private Map<String, Object> existente(long id) {
		return repositorio.obter(id).orElseThrow(() -> new ErroHttp(404, NAO_ENCONTRADA));
	}

	private Map<String, Object> detalhe(long id) {
		return consulta.detalhe(id).orElseThrow(() -> new ErroHttp(404, NAO_ENCONTRADA));
	}
}
