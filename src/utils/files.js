import { BlobWriter } from "@zip.js/zip.js";
import { groupBy } from "./arrays.js";

/**
 * Finds the basename from a file path.
 * @param {string} path
 * @returns {string}
 */
export function basename(path) {
	return path.slice(path.lastIndexOf("/") + 1);
}
/**
 * Finds the directory name from a file path. Returns an empty string if there are no directories, else will end in /.
 * @param {string} path
 * @returns {string}
 */
export function dirname(path) {
	return path.includes("/")? path.slice(0, path.lastIndexOf("/") + 1) : "";
}
/**
 * Finds the file extension from a file or filename, RETURNING LOWERCASE for simplicity. No "." is included.
 * E.g. `a.foo.ZIP` -> `zip`
 * @param {File | string} filename
 * @returns {string}
 */
export function getFileExtension(filename) {
	if(filename instanceof File) {
		filename = filename.name;
	}
	return filename.slice(filename.lastIndexOf(".") + 1).toLowerCase();
}
/**
 * Removes the (last) file extension from a filename.
 * @param {string} filename
 * @returns {string}
 */
export function removeFileExtension(filename) {
	return filename.includes(".")? filename.slice(0, filename.lastIndexOf(".")) : filename;
}
/**
 * Groups files by their file extensions (lowercased).
 * @param {File[]} files
 * @returns {Record<string, File[] | undefined>}
 */
export function groupByFileExtension(files) {
	return groupBy(files, file => getFileExtension(file));
}

/**
 * Joins many files by concatenating their contents.
 * @param {File[]} files
 * @param {string} [name]
 * @returns {File}
 */
export function concatenateFiles(files, name) {
	return new File(files, name ?? files.map(file => file.name).join(","));
}

/**
 * @param {File} file
 * @param {String} [filename]
 */
export function downloadFile(file, filename = file.name) {
	if(window.HoloBuildsAndroid) {
		downloadFileThroughAndroid(file, filename).catch(error => console.error("Failed to save file in HoloBuilds:", error));
		return;
	}
	let a = document.createElement("a");
	let objectURL = URL.createObjectURL(file);
	a.href = objectURL;
	a.download = filename;
	a.hidden = true;
	document.body.append(a);
	a.click();
	a.remove();
	setTimeout(() => URL.revokeObjectURL(objectURL), 1000);
}

async function downloadFileThroughAndroid(file, filename) {
	let bridge = window.HoloBuildsAndroid;
	if(!bridge.beginDownload(filename, file.type || "application/octet-stream")) {
		throw new Error("Android could not start the file download.");
	}
	let chunkSize = 256 * 1024;
	for(let offset = 0; offset < file.size; offset += chunkSize) {
		let bytes = new Uint8Array(await file.slice(offset, offset + chunkSize).arrayBuffer());
		let binary = "";
		for(let i = 0; i < bytes.length; i++) {
			binary += String.fromCharCode(bytes[i]);
		}
		if(!bridge.writeDownloadChunk(btoa(binary))) {
			throw new Error("Android could not write the file.");
		}
	}
	if(!bridge.finishDownload()) {
		throw new Error("Android could not finish saving the file.");
	}
}

/**
 * Compresses a Blob with a given format using the Compression Streams API.
 * @param {Blob} blob
 * @param {CompressionFormat} [format]
 * @returns {Promise<Blob>}
 */
export async function compressBlob(blob, format = "gzip") {
	let stream = blob.stream().pipeThrough(new CompressionStream(format));
	let response = new Response(stream);
	return await response.blob();
}
/**
 * Decompresses a Blob with a given format using the Compression Streams API.
 * @param {Blob} blob
 * @param {CompressionFormat} [format]
 * @returns {Promise<Blob>}
 */
export async function decompressBlob(blob, format = "gzip") {
	try {
		let stream = blob.stream().pipeThrough(new DecompressionStream(format));
		let response = new Response(stream);
		return await response.blob();
	} catch(e) {
		throw new Error(`Failed to decompress blob using ${format}: ${e}`, { cause: e});
	}
}

/**
 * @param {FileEntry} entry
 * @returns {Promise<Blob>}
 */
export async function zipJsFileEntryToBlob(entry) {
	return await entry.getData(new BlobWriter());
}

/** @import { FileEntry } from "@zip.js/zip.js" */